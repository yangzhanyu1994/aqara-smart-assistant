package com.aqaraassistant.voice

import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 基于面壁 MiniCPM-o Realtime WebSocket（关闭 TTS 音频输出 + 逐字转写指令）实现的语音转文字适配器。
 * 适用于按下说话场景，只需一个面壁 Key 即可替代外部 STT，不与电话/端侧 STT 混用。
 */
class ModelBestRealtimeStt internal constructor(
    private val client: ModelBestRealtimeClient,
    private val modelProvider: () -> String,
    private val fcDuplexForModel: (String) -> Boolean = { ModelBestModelCatalog.isO5ModelId(it) },
    private val postInputSilenceMs: Long = DEFAULT_POST_INPUT_SILENCE_MS,
    private val finalWaitTimeoutMs: Long = DEFAULT_FINAL_WAIT_TIMEOUT_MS,
) : StreamingStt {

    constructor(
        keys: DoubaoAsrApiKeyProvider,
        modelProvider: () -> String,
    ) : this(ModelBestRealtimeClient(keys), modelProvider)

    override fun recognize(microphone: Flow<AudioFrame>): Flow<Transcript> = callbackFlow {
        val modelId = modelProvider().trim().ifEmpty { ModelBestRealtimeConfig.DEFAULT_O45_MODEL }
        val isFc = fcDuplexForModel(modelId)
        val session = client.connect(
            ModelBestRealtimeConfig(
                model = modelId,
                fcDuplex = isFc,
                systemPrompt = TRANSCRIBE_SYSTEM_PROMPT,
                tools = emptyList(),
                generateAudio = false,
            ),
        )

        val readySignal = CompletableDeferred<Unit>()
        val terminalSignal = CompletableDeferred<String>()
        val transcriptBuffer = StringBuilder()
        var finalEmitted = false

        val eventJob = launch {
            session.events.collect { ev ->
                when (ev) {
                    is ModelBestRealtimeEvent.Queued -> Unit
                    ModelBestRealtimeEvent.Ready -> readySignal.complete(Unit)
                    is ModelBestRealtimeEvent.Listening -> {
                        val t = ev.transcript?.trim().orEmpty()
                        if (t.isNotEmpty() && transcriptBuffer.isEmpty()) {
                            transcriptBuffer.append(t)
                            trySend(Transcript.Interim(t))
                        }
                    }
                    is ModelBestRealtimeEvent.SpokenDelta -> {
                        val delta = ev.text.orEmpty()
                        if (delta.isNotEmpty()) {
                            transcriptBuffer.append(delta)
                            trySend(Transcript.Interim(transcriptBuffer.toString().trim()))
                        }
                    }
                    is ModelBestRealtimeEvent.SpokenEnd -> {
                        val candidate = ev.fullText?.trim()?.takeIf { it.isNotEmpty() }
                            ?: transcriptBuffer.toString().trim()
                        val isFinalTurn = ev.reason == null || ev.reason == "turn_eos" || !isFc
                        if (candidate.isNotEmpty() && isFinalTurn) {
                            terminalSignal.complete(candidate)
                        } else if (candidate.isNotEmpty() && isFc && ev.reason == "listen") {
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
        }

        try {
            coroutineScope {
                val pendingPreReady = ByteArrayOutputStream()
                var sessionReady = false
                microphone.collect { frame ->
                    if (frame.bytes.isEmpty()) return@collect
                    if (!sessionReady && readySignal.isCompleted) {
                        readySignal.await()
                        sessionReady = true
                        val buffered = pendingPreReady.toByteArray()
                        if (buffered.isNotEmpty()) {
                            session.sendAudioPcm16k(buffered)
                            pendingPreReady.reset()
                        }
                    }
                    if (!sessionReady) {
                        if (pendingPreReady.size() < MAX_PRE_READY_PCM16_BYTES) {
                            val remain = MAX_PRE_READY_PCM16_BYTES - pendingPreReady.size()
                            val toWrite = minOf(frame.bytes.size, remain)
                            pendingPreReady.write(frame.bytes, 0, toWrite)
                        }
                    } else {
                        session.sendAudioPcm16k(frame.bytes)
                    }
                }

                // 若用户松手时会话尚未建连完成，等待 Ready（若握手失败会在此抛异常）
                if (!sessionReady) {
                    val waitOk = withTimeoutOrNull(HANDSHAKE_WAIT_TIMEOUT_MS) {
                        readySignal.await()
                    } ?: throw IllegalStateException("等待面壁语音服务就绪超时")
                    @Suppress("UNUSED_VARIABLE")
                    val ignored = waitOk
                    val buffered = pendingPreReady.toByteArray()
                    if (buffered.isNotEmpty()) {
                        session.sendAudioPcm16k(buffered)
                        pendingPreReady.reset()
                    }
                }

                // 补齐末尾静音以触发 VAD/Unit 结束本轮识别（FC 模式每 Unit 为 1s = 32,000B）
                val silenceDurationMs = if (isFc) maxOf(postInputSilenceMs, 1_100L) else postInputSilenceMs
                val silenceBytes = ((ModelBestAudioCodec.INPUT_SAMPLE_RATE_HZ * 2L * silenceDurationMs) / 1_000L).toInt()
                if (silenceBytes > 0) {
                    session.sendAudioPcm16k(ByteArray(silenceBytes))
                }
            }

            val recognized = withTimeoutOrNull(finalWaitTimeoutMs) {
                terminalSignal.await()
            } ?: transcriptBuffer.toString().trim()

            // 给少量尾包合并窗口，若 terminalSignal 在超时前已有部分但未收齐则用最新缓存
            if (recognized.isNotBlank() && !finalEmitted) {
                finalEmitted = true
                trySend(Transcript.Final(recognized.trim()))
            } else if (!finalEmitted) {
                delay(50L)
                val fallback = transcriptBuffer.toString().trim()
                if (fallback.isNotBlank()) {
                    finalEmitted = true
                    trySend(Transcript.Final(fallback))
                }
            }
            session.close()
            close()
        } catch (c: CancellationException) {
            session.close()
            throw c
        } catch (t: Throwable) {
            session.close()
            close(t)
        } finally {
            eventJob.cancel()
        }

        awaitClose {
            eventJob.cancel()
            session.close()
        }
    }

    companion object {
        private const val DEFAULT_POST_INPUT_SILENCE_MS = 1_200L
        private const val DEFAULT_FINAL_WAIT_TIMEOUT_MS = 8_000L
        private const val HANDSHAKE_WAIT_TIMEOUT_MS = 15_000L
        private const val MAX_PRE_READY_PCM16_BYTES = ModelBestAudioCodec.INPUT_SAMPLE_RATE_HZ * 2 * 60

        internal const val TRANSCRIBE_SYSTEM_PROMPT =
            "你是纯语音转文字引擎。请只逐字输出用户音频中说出的原始内容，不要回答问题、不要解释、不要寒暄、不要添加任何前缀或标点修饰。若未检测到清晰人声请不要输出任何文字。"
    }
}
