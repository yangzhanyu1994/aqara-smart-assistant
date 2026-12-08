package com.aqaraassistant.voice

import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 基于面壁 MiniCPM-o Realtime WebSocket（关闭 TTS 音频输出 + 逐字转写指令）实现的语音转文字适配器。
 * - 支持异步并行建连与麦克风录音缓冲，避免阻塞 `AndroidPcmMicrophone`（`CONSUMER_STALLED`）；
 * - 支持松手后分片下发与尾端静音触发 VAD，收到增量文本后静默收敛快速结束，防止长时挂起。
 */
class ModelBestRealtimeStt internal constructor(
    private val client: ModelBestRealtimeClient,
    private val modelResolver: suspend () -> String,
    private val fcDuplexForModel: (String) -> Boolean = { ModelBestModelCatalog.isO5ModelId(it) },
    private val postInputSilenceMs: Long = DEFAULT_POST_INPUT_SILENCE_MS,
    private val finalWaitTimeoutMs: Long = DEFAULT_FINAL_WAIT_TIMEOUT_MS,
    private val chunkPaceMs: Long = DEFAULT_CHUNK_PACE_MS,
    private val silenceChunkPaceMs: Long = DEFAULT_SILENCE_CHUNK_PACE_MS,
    private val quietAfterTextMs: Long = DEFAULT_QUIET_AFTER_TEXT_MS,
) : StreamingStt {

    constructor(
        keys: DoubaoAsrApiKeyProvider,
        modelResolver: suspend () -> String,
    ) : this(ModelBestRealtimeClient(keys), modelResolver)

    override fun recognize(microphone: Flow<AudioFrame>): Flow<Transcript> = callbackFlow {
        val readySignal = CompletableDeferred<Unit>()
        val terminalSignal = CompletableDeferred<String>()
        val transcriptBuffer = StringBuilder()
        val lastDeltaAtMs = AtomicLong(0L)
        val hasReceivedText = AtomicBoolean(false)
        val preReadyBuffer = ByteArrayOutputStream()
        val bufferLock = Any()
        val sessionReady = AtomicBoolean(false)
        val activeSession = AtomicReference<ModelBestRealtimeSession?>(null)
        val resolvedFc = AtomicBoolean(false)

        // 异步建连，绝不阻塞上游麦克风采集流
        val connectJob = launch {
            try {
                val rawModel = modelResolver().trim().ifEmpty { ModelBestRealtimeConfig.DEFAULT_O45_MODEL }
                val isFc = fcDuplexForModel(rawModel)
                resolvedFc.set(isFc)
                val session = client.connect(
                    ModelBestRealtimeConfig(
                        model = rawModel,
                        fcDuplex = isFc,
                        systemPrompt = TRANSCRIBE_SYSTEM_PROMPT,
                        tools = emptyList(),
                        generateAudio = false,
                    ),
                )
                activeSession.set(session)
                session.events.collect { ev ->
                    when (ev) {
                        is ModelBestRealtimeEvent.Queued -> Unit
                        ModelBestRealtimeEvent.Ready -> {
                            sessionReady.set(true)
                            readySignal.complete(Unit)
                        }
                        is ModelBestRealtimeEvent.Listening -> {
                            val t = ev.transcript?.trim().orEmpty()
                            if (t.isNotEmpty() && transcriptBuffer.isEmpty()) {
                                transcriptBuffer.append(t)
                                hasReceivedText.set(true)
                                lastDeltaAtMs.set(System.currentTimeMillis())
                                trySend(Transcript.Interim(t))
                            }
                        }
                        is ModelBestRealtimeEvent.SpokenDelta -> {
                            val delta = ev.text.orEmpty()
                            if (delta.isNotEmpty()) {
                                transcriptBuffer.append(delta)
                                hasReceivedText.set(true)
                                lastDeltaAtMs.set(System.currentTimeMillis())
                                trySend(Transcript.Interim(transcriptBuffer.toString().trim()))
                            }
                        }
                        is ModelBestRealtimeEvent.SpokenEnd -> {
                            val candidate = ev.fullText?.trim()?.takeIf { it.isNotEmpty() }
                                ?: transcriptBuffer.toString().trim()
                            if (candidate.isNotEmpty()) {
                                terminalSignal.complete(candidate)
                            }
                        }
                        is ModelBestRealtimeEvent.Error -> {
                            val err = IllegalStateException(ev.message)
                            readySignal.completeExceptionally(err)
                            terminalSignal.completeExceptionally(err)
                        }
                        is ModelBestRealtimeEvent.Closed -> {
                            if (!readySignal.isCompleted) {
                                readySignal.completeExceptionally(
                                    IllegalStateException(ev.reason ?: "面壁实时连接已关闭"),
                                )
                            }
                            if (!terminalSignal.isCompleted) {
                                terminalSignal.complete(transcriptBuffer.toString().trim())
                            }
                        }
                        is ModelBestRealtimeEvent.ToolCallRequested,
                        is ModelBestRealtimeEvent.Warning,
                        -> Unit
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                readySignal.completeExceptionally(t)
                terminalSignal.completeExceptionally(t)
            }
        }

        val uplink = ByteArrayOutputStream()
        try {
            coroutineScope {
                microphone.collect { frame ->
                    if (frame.bytes.isEmpty()) return@collect
                    val sess = activeSession.get()
                    if (sessionReady.get() && sess != null) {
                        val pending = synchronized(bufferLock) {
                            preReadyBuffer.toByteArray().also { preReadyBuffer.reset() }
                        }
                        if (pending.isNotEmpty()) uplink.write(pending)
                        uplink.write(frame.bytes)
                        // 官方音频双工按约 1 秒一步。200ms 一包会被当成多次强制 listen，短句永远没有文字。
                        val full = pullUplink(uplink, flushTail = false)
                        if (full.isNotEmpty()) sendPacedPcm16(sess, full, STREAM_CHUNK_BYTES, chunkPaceMs)
                    } else {
                        synchronized(bufferLock) {
                            if (preReadyBuffer.size() < MAX_PRE_READY_PCM16_BYTES) {
                                val remain = MAX_PRE_READY_PCM16_BYTES - preReadyBuffer.size()
                                val toWrite = minOf(frame.bytes.size, remain)
                                preReadyBuffer.write(frame.bytes, 0, toWrite)
                            }
                        }
                    }
                }

                // 录音已结束（松手）：等待建连完成并刷出不足 1 秒的尾包，不能在 stop 时丢掉。
                val readyOk = withTimeoutOrNull(HANDSHAKE_WAIT_TIMEOUT_MS) {
                    readySignal.await()
                    true
                }
                if (readyOk != true) {
                    throw IllegalStateException("等待面壁语音服务就绪超时，请检查网络或切换手机系统识别")
                }

                val sess = activeSession.get() ?: throw IllegalStateException("面壁实时会话尚未建立")
                val pending = synchronized(bufferLock) {
                    preReadyBuffer.toByteArray().also { preReadyBuffer.reset() }
                }
                if (pending.isNotEmpty()) uplink.write(pending)
                val tail = pullUplink(uplink, flushTail = true)
                if (tail.isNotEmpty()) sendPacedPcm16(sess, tail, STREAM_CHUNK_BYTES, chunkPaceMs)

                // 下发尾端静音分片（共 ~2 秒）触发服务端 VAD / Unit 结束本轮识别
                val silenceMs = if (resolvedFc.get()) maxOf(postInputSilenceMs, 2_000L) else postInputSilenceMs
                val silenceChunkCount = ((silenceMs + SILENCE_CHUNK_MS - 1L) / SILENCE_CHUNK_MS).toInt().coerceAtLeast(1)
                val silenceChunk = ByteArray(SILENCE_CHUNK_BYTES)
                repeat(silenceChunkCount) { idx ->
                    sess.sendAudioPcm16k(silenceChunk)
                    if (silenceChunkPaceMs > 0L && idx < silenceChunkCount - 1) {
                        delay(silenceChunkPaceMs)
                    }
                }
            }

            // 同时启动「增量静默快速收敛」监视器，避免服务端未下发 response.done 时干等整段超时
            val quietFinisher = launch {
                while (isActive && !terminalSignal.isCompleted) {
                    if (hasReceivedText.get()) {
                        val elapsed = System.currentTimeMillis() - lastDeltaAtMs.get()
                        if (elapsed >= quietAfterTextMs) {
                            val candidate = transcriptBuffer.toString().trim()
                            if (candidate.isNotEmpty()) {
                                terminalSignal.complete(candidate)
                                break
                            }
                        }
                    }
                    delay(50L)
                }
            }

            val recognized = try {
                withTimeoutOrNull(finalWaitTimeoutMs) {
                    terminalSignal.await()
                } ?: transcriptBuffer.toString().trim()
            } finally {
                quietFinisher.cancel()
            }

            if (recognized.isNotBlank()) {
                trySend(Transcript.Final(recognized.trim()))
            }
            activeSession.get()?.close()
            close()
        } catch (c: CancellationException) {
            activeSession.get()?.close()
            throw c
        } catch (t: Throwable) {
            activeSession.get()?.close()
            close(t)
        } finally {
            connectJob.cancel()
        }

        awaitClose {
            connectJob.cancel()
            activeSession.get()?.close()
        }
    }

    private fun pullUplink(uplink: ByteArrayOutputStream, flushTail: Boolean): ByteArray {
        val all = uplink.toByteArray()
        val take = if (flushTail) all.size else (all.size / STREAM_CHUNK_BYTES) * STREAM_CHUNK_BYTES
        if (take <= 0) return ByteArray(0)
        uplink.reset()
        if (all.size > take) uplink.write(all, take, all.size - take)
        return all.copyOf(take)
    }

    private suspend fun sendPacedPcm16(
        session: ModelBestRealtimeSession,
        pcmBytes: ByteArray,
        chunkBytes: Int,
        paceMs: Long,
    ) {
        var offset = 0
        while (offset < pcmBytes.size) {
            val end = minOf(pcmBytes.size, offset + chunkBytes)
            session.sendAudioPcm16k(pcmBytes.copyOfRange(offset, end))
            offset = end
            if (paceMs > 0L && offset < pcmBytes.size) {
                delay(paceMs)
            }
        }
    }

    companion object {
        private const val DEFAULT_POST_INPUT_SILENCE_MS = 2_000L
        private const val DEFAULT_FINAL_WAIT_TIMEOUT_MS = 8_000L
        private const val HANDSHAKE_WAIT_TIMEOUT_MS = 10_000L
        private const val DEFAULT_CHUNK_PACE_MS = 30L
        private const val DEFAULT_SILENCE_CHUNK_PACE_MS = 120L
        private const val DEFAULT_QUIET_AFTER_TEXT_MS = 1_200L
        private const val STREAM_CHUNK_BYTES = ModelBestAudioCodec.INPUT_SAMPLE_RATE_HZ * 2 // 1s mono PCM16
        private const val SILENCE_CHUNK_MS = 500L
        private const val SILENCE_CHUNK_BYTES = ModelBestAudioCodec.INPUT_SAMPLE_RATE_HZ // 0.5s = 8000*2 = 16000B
        private const val MAX_PRE_READY_PCM16_BYTES = ModelBestAudioCodec.INPUT_SAMPLE_RATE_HZ * 2 * 60

        internal const val TRANSCRIBE_SYSTEM_PROMPT =
            "你是语音转文字引擎。请只逐字输出用户音频里说出的原话，不要回答问题、不要解释、不要寒暄。即使用户只说了很短的一句，也要原样写出来，不要留空。"
    }
}
