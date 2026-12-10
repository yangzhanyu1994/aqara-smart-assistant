package com.aqaraassistant.voice

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * 面壁智能（ModelBest）Realtime WebSocket 会话配置：
 * - 支持 `minicpm-o5-realtime`（FC 双工 v5：工具调用 + 思考 + Unit 流控）
 * - 兼容 `MiniCPM-o-4.5-Realtime`（普通全双工音频交互）
 */
data class ModelBestRealtimeConfig(
    val model: String = DEFAULT_O5_MODEL,
    val fcDuplex: Boolean = true,
    val systemPrompt: String = "你是一个自然、简洁的智能家居语音助手。",
    val tools: List<JsonObject> = emptyList(),
    val ttsPromptAudioWav16kBase64: String? = null,
    val generateAudio: Boolean = true,
    val endpointBaseUrl: String = OFFICIAL_WSS_ENDPOINT,
    val mode: String = "audio",
    val unitIntervalMs: Long = 1_000L,
    val queueFallbackDelayMs: Long = 1_500L,
) {
    companion object {
        const val OFFICIAL_WSS_ENDPOINT = "wss://api.modelbest.cn/v1/realtime"
        const val DEFAULT_O5_MODEL = "minicpm-o5-realtime"
        const val DEFAULT_O45_MODEL = "MiniCPM-o-4.5-Realtime"
    }
}

sealed interface ModelBestRealtimeEvent {
    data class Queued(val position: Int?) : ModelBestRealtimeEvent
    data object Ready : ModelBestRealtimeEvent
    data class Listening(val transcript: String?) : ModelBestRealtimeEvent
    data class SpokenDelta(val text: String?, val pcm24k: ByteArray?) : ModelBestRealtimeEvent
    data class SpokenEnd(val fullText: String?, val reason: String?) : ModelBestRealtimeEvent
    data class ToolCallRequested(
        val toolCallId: String,
        val name: String,
        val argumentsJson: String,
    ) : ModelBestRealtimeEvent
    data class Warning(val message: String) : ModelBestRealtimeEvent
    data class Error(val message: String) : ModelBestRealtimeEvent
    data class Closed(val reason: String?) : ModelBestRealtimeEvent
}

interface ModelBestRealtimeSession {
    val events: Flow<ModelBestRealtimeEvent>
    fun sendAudioPcm16k(pcm16Le: ByteArray)
    fun sendToolResult(toolCallId: String, content: String)
    fun interrupt()
    fun close()
}

/**
 * 面壁智能 Realtime WebSocket 客户端。
 * 遵循排队 -> `session.init` -> `session.created` -> `input.append` -> `session.close` 状态机。
 */
class ModelBestRealtimeClient internal constructor(
    private val httpClient: OkHttpClient,
    private val keyProvider: DoubaoAsrApiKeyProvider,
) {
    constructor(keyProvider: DoubaoAsrApiKeyProvider) : this(
        httpClient = DoubaoVoiceHttpClient.instance.newBuilder()
            .pingInterval(0, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .build(),
        keyProvider = keyProvider,
    )

    suspend fun connect(config: ModelBestRealtimeConfig): ModelBestRealtimeSession {
        val apiKey = keyProvider.get()?.trim().orEmpty()
        require(apiKey.isNotEmpty() && apiKey.none { it !in '!'..'~' }) {
            "缺少有效的 ModelBest API Key"
        }
        val effectiveMode = if (config.fcDuplex) "audio" else config.mode.ifBlank { "audio" }
        if (!config.fcDuplex && !ModelBestModelCatalog.isO5ModelId(config.model) &&
            effectiveMode == "audio" && config.generateAudio && config.ttsPromptAudioWav16kBase64 != null
        ) {
            require(ModelBestVoiceReference.toFloat32Base64(config.ttsPromptAudioWav16kBase64) != null) {
                "O4.5 参考音频格式无效或没有有效声音"
            }
        }
        val httpBase = config.endpointBaseUrl
            .replaceFirst("wss://", "https://")
            .replaceFirst("ws://", "http://")
        val targetUrl = httpBase.toHttpUrl().newBuilder()
            .addQueryParameter("mode", effectiveMode)
            .addQueryParameter("model", config.model)
            .build()
            .toString()
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")

        return ManagedSession(httpClient, targetUrl, apiKey, config).also { it.start() }
    }

    private class ManagedSession(
        private val httpClient: OkHttpClient,
        private val url: String,
        private val apiKey: String,
        private val config: ModelBestRealtimeConfig,
    ) : ModelBestRealtimeSession {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val eventChannel = Channel<ModelBestRealtimeEvent>(capacity = 128)
        override val events: Flow<ModelBestRealtimeEvent> = eventChannel.receiveAsFlow()

        private val sendLock = Any()
        private val unitBuffer = ByteArrayOutputStream()
        private val unitIndex = AtomicInteger(0)
        private val initSent = AtomicBoolean(false)
        private val created = AtomicBoolean(false)
        private val closed = AtomicBoolean(false)
        private val pendingForceListen = AtomicBoolean(false)
        private val downWavState = ModelBestAudioCodec.WavStreamState(
            sampleRate = ModelBestAudioCodec.OUTPUT_SAMPLE_RATE_HZ,
            channels = 1,
            bitsPerSample = 32,
            isFloat = true,
            headerParsed = false,
        )

        // Only the documented O4.5 audio duplex mode uses listen boundaries.
        private val o45Audio = !config.fcDuplex && !ModelBestModelCatalog.isO5ModelId(config.model) &&
            config.mode.ifBlank { "audio" } == "audio" && config.generateAudio
        private var o45DocumentedOutput = false
        private var o45Speaking = false
        private var o45ResponseId: String? = null
        private var o45AudioBytes = 0L

        @Volatile private var webSocket: WebSocket? = null
        @Volatile private var unitTickerJob: Job? = null
        @Volatile private var queueFallbackJob: Job? = null
        @Volatile private var lastUnitSentAtMs: Long = 0L

        fun start() {
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $apiKey")
                .build()
            webSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    queueFallbackJob?.cancel()
                    queueFallbackJob = scope.launch {
                        delay(config.queueFallbackDelayMs)
                        sendSessionInitOnce()
                    }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleServerFrame(text)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    val code = response?.code
                    val rawBody = runCatching { response?.body?.string() }.getOrNull()
                    try { response?.close() } catch (_: Exception) {}
                    val serverMsg = ModelBestModelCatalog.extractServerErrorMessage(rawBody)
                    val baseMsg = when (code) {
                        401, 403 -> "ModelBest API Key 鉴权失败（HTTP $code）"
                        404 -> "模型不可用或不存在（HTTP 404），请点击“读取面壁可用模型”或检查模型 ID"
                        429 -> "ModelBest 实时接口并发或额度受限（HTTP 429）"
                        null -> t.message?.take(100) ?: "WebSocket 连接中断"
                        else -> "连接失败（HTTP $code）"
                    }
                    val msg = if (serverMsg != null && code != null) {
                        "$baseMsg：$serverMsg"
                    } else {
                        baseMsg
                    }.take(180)
                    if (!closed.getAndSet(true)) {
                        publishEvent(ModelBestRealtimeEvent.Error(msg))
                        shutdownInternals()
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (!closed.getAndSet(true)) {
                        finishO45Output("socket_closed")
                        publishEvent(ModelBestRealtimeEvent.Closed(reason.ifBlank { null }))
                        shutdownInternals()
                    }
                }
            })
        }

        override fun sendAudioPcm16k(pcm16Le: ByteArray) {
            if (!created.get() || closed.get() || pcm16Le.isEmpty()) return
            if (!config.fcDuplex) {
                val floatBytes = ModelBestAudioCodec.pcm16ToFloat32Bytes(pcm16Le)
                if (floatBytes.isEmpty()) return
                val force = pendingForceListen.getAndSet(false)
                val frame = buildJsonObject {
                    put("type", "input.append")
                    put("input", buildJsonObject {
                        put("audio", Base64.getEncoder().encodeToString(floatBytes))
                        if (force) put("force_listen", true)
                    })
                }
                sendJson(frame)
                return
            }

            synchronized(sendLock) {
                unitBuffer.write(pcm16Le)
                while (unitBuffer.size() >= FC_UNIT_INT16_BYTES) {
                    val all = unitBuffer.toByteArray()
                    val unitPcm16 = all.copyOfRange(0, FC_UNIT_INT16_BYTES)
                    unitBuffer.reset()
                    if (all.size > FC_UNIT_INT16_BYTES) {
                        unitBuffer.write(all, FC_UNIT_INT16_BYTES, all.size - FC_UNIT_INT16_BYTES)
                    }
                    sendFcUnitLocked(ModelBestAudioCodec.pcm16ToFloat32Bytes(unitPcm16))
                }
            }
        }

        override fun sendToolResult(toolCallId: String, content: String) {
            if (!created.get() || closed.get()) return
            val payload = buildJsonObject {
                put("type", "input.tool_result")
                put("tool_call_id", toolCallId)
                put("content", content)
            }
            sendJson(payload)
        }

        override fun interrupt() {
            if (!config.fcDuplex) {
                pendingForceListen.set(true)
            }
        }

        override fun close() {
            if (closed.get()) return
            // stop 之前把不足 1 秒的尾包补齐发出，避免松手时 unit 缓冲被直接丢掉。
            synchronized(sendLock) {
                if (!closed.get() && config.fcDuplex && created.get() && unitBuffer.size() > 0) {
                    val raw = unitBuffer.toByteArray()
                    val padded = ByteArray(FC_UNIT_INT16_BYTES)
                    raw.copyInto(padded, endIndex = minOf(raw.size, padded.size))
                    unitBuffer.reset()
                    sendFcUnitLocked(ModelBestAudioCodec.pcm16ToFloat32Bytes(padded))
                }
            }
            if (closed.getAndSet(true)) return
            runCatching {
                webSocket?.send(buildJsonObject { put("type", "session.close") }.toString())
            }
            runCatching { webSocket?.close(1000, "client_closed") }
            shutdownInternals()
        }

        private fun sendSessionInitOnce() {
            if (closed.get() || !initSent.compareAndSet(false, true)) return
            val initFrame = if (config.fcDuplex) {
                buildJsonObject {
                    put("type", "session.init")
                    put("payload", buildJsonObject {
                        put("fc_duplex", true)
                        put("protocol_version", "5")
                        put("system", buildJsonObject {
                            put("segments", buildJsonArray {
                                add(buildJsonObject {
                                    put("kind", "text")
                                    put("text", config.systemPrompt)
                                })
                            })
                            put("tools", JsonArray(config.tools))
                        })
                        if (config.generateAudio) {
                            val wavB64 = config.ttsPromptAudioWav16kBase64?.takeIf { it.isNotBlank() }
                                ?: Base64.getEncoder().encodeToString(
                                    ModelBestAudioCodec.encodePcm16ToWav16k(
                                        ByteArray(ModelBestAudioCodec.INPUT_SAMPLE_RATE_HZ * 2),
                                        sourceSampleRate = ModelBestAudioCodec.INPUT_SAMPLE_RATE_HZ,
                                    ),
                                )
                            put("tts_prompt_audio", buildJsonObject {
                                put("source", "base64")
                                put("format", "wav")
                                put("data", wavB64)
                            })
                        }
                        put("generate_audio", config.generateAudio)
                        put("config", buildJsonObject {
                            put("decoding_policy", "constrained_decoding")
                        })
                    })
                }
            } else if (ModelBestModelCatalog.isO5ModelId(config.model)) {
                buildJsonObject {
                    put("type", "session.init")
                    put("payload", buildJsonObject {
                        put("system_prompt", config.systemPrompt)
                        put("use_tts", config.generateAudio)
                    })
                }
            } else if (o45Audio) {
                buildJsonObject {
                    put("type", "session.init")
                    put("payload", buildJsonObject {
                        put("system_prompt", config.systemPrompt)
                        put("config", buildJsonObject {
                            put("length_penalty", 1.1)
                        })
                        config.ttsPromptAudioWav16kBase64?.let { wav ->
                            val pcm = ModelBestVoiceReference.toFloat32Base64(wav)
                            if (pcm != null) {
                                put("voice", buildJsonObject {
                                    put("ref_audio_base64", pcm)
                                    put("tts_ref_audio_base64", pcm)
                                })
                            }
                        }
                    })
                }
            } else {
                buildJsonObject {
                    put("type", "session.init")
                    put("payload", buildJsonObject {
                        put("system_prompt", config.systemPrompt)
                        put("config", buildJsonObject {
                            put("max_tokens", 1024)
                            put("temperature", if (config.generateAudio) 0.7 else 0.0)
                            put("tts_enabled", config.generateAudio)
                        })
                    })
                }
            }
            sendJson(initFrame)
        }

        private fun sendFcUnitLocked(float32AudioBytes: ByteArray) {
            if (closed.get() || !created.get()) return
            val idx = unitIndex.getAndIncrement()
            lastUnitSentAtMs = System.currentTimeMillis()
            val frame = buildJsonObject {
                put("type", "input.append")
                put("input", buildJsonObject {
                    put("input_id", "unit_%06d".format(idx))
                    put("sample_rate", ModelBestAudioCodec.INPUT_SAMPLE_RATE_HZ)
                    put("audio_base64", Base64.getEncoder().encodeToString(float32AudioBytes))
                })
            }
            sendJson(frame)
        }

        private fun startFcUnitTicker() {
            if (!config.fcDuplex) return
            unitTickerJob?.cancel()
            lastUnitSentAtMs = System.currentTimeMillis()
            unitTickerJob = scope.launch {
                val interval = config.unitIntervalMs.coerceAtLeast(100L)
                while (isActive && !closed.get()) {
                    delay(interval)
                    if (closed.get() || !created.get()) break
                    val now = System.currentTimeMillis()
                    if (now - lastUnitSentAtMs >= interval) {
                        synchronized(sendLock) {
                            if (closed.get() || !created.get()) return@synchronized
                            val buffered = unitBuffer.size()
                            if (buffered > 0) {
                                val padded = ByteArray(FC_UNIT_INT16_BYTES)
                                val raw = unitBuffer.toByteArray()
                                raw.copyInto(padded, 0, 0, minOf(raw.size, padded.size))
                                unitBuffer.reset()
                                sendFcUnitLocked(ModelBestAudioCodec.pcm16ToFloat32Bytes(padded))
                            } else {
                                sendFcUnitLocked(ModelBestAudioCodec.silence16kFloat32Unit())
                            }
                        }
                    }
                }
            }
        }

        private fun handleServerFrame(rawText: String) {
            val json = try {
                Json.parseToJsonElement(rawText) as? JsonObject
            } catch (_: IllegalArgumentException) {
                return
            } ?: return
            when (val type = json["type"]?.jsonPrimitive?.contentOrNull.orEmpty()) {
                "session.queued" -> {
                    queueFallbackJob?.cancel()
                    val pos = json["position"]?.jsonPrimitive?.intOrNull
                    publishEvent(ModelBestRealtimeEvent.Queued(pos))
                }
                "session.queue_done" -> {
                    queueFallbackJob?.cancel()
                    sendSessionInitOnce()
                }
                "session.created" -> {
                    queueFallbackJob?.cancel()
                    initSent.set(true)
                    if (created.compareAndSet(false, true)) {
                        startFcUnitTicker()
                        publishEvent(ModelBestRealtimeEvent.Ready)
                    }
                }
                "response.spoken.delta" -> {
                    val text = extractSpokenText(json)
                    val pcm24k = decodeAudioDelta(json["audio"]?.jsonPrimitive?.contentOrNull)
                    if (!text.isNullOrEmpty() || (pcm24k != null && pcm24k.isNotEmpty())) {
                        publishEvent(ModelBestRealtimeEvent.SpokenDelta(text, pcm24k))
                    }
                }
                "response.spoken.end" -> {
                    if (!o45Audio || !o45DocumentedOutput) {
                        val fullText = json["full_text"]?.jsonPrimitive?.contentOrNull
                        val reason = json["reason"]?.jsonPrimitive?.contentOrNull
                        publishEvent(ModelBestRealtimeEvent.SpokenEnd(fullText, reason))
                    }
                }
                "response.tool_call.done" -> {
                    val hasError = json["error"] != null && json["error"] !is kotlinx.serialization.json.JsonNull
                    if (hasError) return
                    val toolCallId = json["tool_call_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val callObj = json["call"] as? JsonObject ?: return
                    val name = callObj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (toolCallId.isBlank() || name.isBlank()) return
                    val argsEl = callObj["arguments"]
                    val argsJson = when {
                        argsEl is JsonPrimitive && argsEl.isString -> argsEl.content
                        argsEl is JsonObject -> argsEl.toString()
                        else -> "{}"
                    }
                    publishEvent(ModelBestRealtimeEvent.ToolCallRequested(toolCallId, name, argsJson))
                }
                "response.output_text.delta" -> {
                    val text = json["text"]?.jsonPrimitive?.contentOrNull
                        ?: json["delta"]?.jsonPrimitive?.contentOrNull
                    if (!text.isNullOrEmpty()) {
                        publishEvent(ModelBestRealtimeEvent.SpokenDelta(text, null))
                    }
                }
                "response.output_audio.delta" -> {
                    val b64 = json["audio"]?.jsonPrimitive?.contentOrNull
                        ?: json["delta"]?.jsonPrimitive?.contentOrNull
                    val pcm24k = decodeAudioDelta(b64)
                    if (pcm24k != null && pcm24k.isNotEmpty()) {
                        publishEvent(ModelBestRealtimeEvent.SpokenDelta(null, pcm24k))
                    }
                }
                "response.output.delta" -> {
                    if (o45Audio) {
                        handleO45Output(json)
                        return
                    }
                    when (json["kind"]?.jsonPrimitive?.contentOrNull) {
                        "text" -> {
                            val text = json["text"]?.jsonPrimitive?.contentOrNull
                            if (!text.isNullOrEmpty()) {
                                publishEvent(ModelBestRealtimeEvent.SpokenDelta(text, null))
                            }
                        }
                        "audio" -> {
                            val b64 = json["audio"]?.jsonPrimitive?.contentOrNull
                                ?: json["delta"]?.jsonPrimitive?.contentOrNull
                            val pcm24k = decodeAudioDelta(b64)
                            if (pcm24k != null && pcm24k.isNotEmpty()) {
                                publishEvent(ModelBestRealtimeEvent.SpokenDelta(null, pcm24k))
                            }
                        }
                        "listen" -> {
                            val t = json["text"]?.jsonPrimitive?.contentOrNull
                                ?: json["transcript"]?.jsonPrimitive?.contentOrNull
                            publishEvent(ModelBestRealtimeEvent.Listening(t))
                        }
                    }
                }
                "response.listen" -> {
                    val t = json["text"]?.jsonPrimitive?.contentOrNull
                        ?: json["transcript"]?.jsonPrimitive?.contentOrNull
                    publishEvent(ModelBestRealtimeEvent.Listening(t))
                }
                "response.done" -> {
                    // Legacy/text endpoints may use done. Documented O4.5 audio
                    // duplex instead ends a speaking interval on kind=listen.
                    if (!o45Audio || !o45DocumentedOutput) {
                        val full = json["full_text"]?.jsonPrimitive?.contentOrNull
                        publishEvent(ModelBestRealtimeEvent.SpokenEnd(full, "turn_eos"))
                    }
                }
                "response.warning" -> {
                    val msg = json["message"]?.jsonPrimitive?.contentOrNull ?: type
                    publishEvent(ModelBestRealtimeEvent.Warning(msg))
                }
                "error" -> {
                    val msg = json["message"]?.jsonPrimitive?.contentOrNull
                        ?: (json["error"] as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
                        ?: json["code"]?.jsonPrimitive?.contentOrNull
                        ?: "ModelBest 实时会话错误"
                    if (!closed.getAndSet(true)) {
                        publishEvent(ModelBestRealtimeEvent.Error(msg))
                        shutdownInternals()
                    }
                }
                "session.closed" -> {
                    val reason = json["reason"]?.jsonPrimitive?.contentOrNull
                    if (!closed.getAndSet(true)) {
                        finishO45Output("session_closed")
                        publishEvent(ModelBestRealtimeEvent.Closed(reason))
                        shutdownInternals()
                    }
                }
                // 思考过程、unit.started/committed 等其余未知事件按文档忽略或内部消费
                else -> Unit
            }
        }

        private fun handleO45Output(json: JsonObject) {
            val kind = json["kind"]?.jsonPrimitive?.contentOrNull
            when (kind) {
                "listen" -> {
                    o45DocumentedOutput = true
                    finishO45Output("listen")
                    // Listen is a boundary even when the provider supplies no transcript.
                    publishEvent(ModelBestRealtimeEvent.Listening(json["transcript"]?.jsonPrimitive?.contentOrNull))
                }
                "text", "audio" -> {
                    o45DocumentedOutput = true
                    o45Speaking = true
                    // response_id associates chunks, not necessarily a new conversational turn.
                    o45ResponseId = json["response_id"]?.jsonPrimitive?.contentOrNull ?: o45ResponseId
                    if (kind == "text") {
                        val text = json["text"]?.jsonPrimitive?.contentOrNull
                        if (!text.isNullOrEmpty()) publishEvent(ModelBestRealtimeEvent.SpokenDelta(text, null))
                    } else {
                        val pcm = decodeAudioDelta(json["audio"]?.jsonPrimitive?.contentOrNull)
                        if (pcm != null && pcm.isNotEmpty()) {
                            o45AudioBytes += pcm.size.toLong()
                            publishEvent(ModelBestRealtimeEvent.SpokenDelta(null, pcm))
                        } else {
                            publishEvent(ModelBestRealtimeEvent.Warning("面壁 O4.5 返回空白或无效音频分片"))
                        }
                    }
                }
            }
        }

        private fun finishO45Output(reason: String) {
            if (!o45Audio || !o45Speaking) return
            o45Speaking = false
            // Do not log raw speech, transcript, response ID or credentials.
            if (o45AudioBytes == 0L) {
                publishEvent(ModelBestRealtimeEvent.Warning("面壁 O4.5 本轮未返回可播放音频"))
            }
            o45AudioBytes = 0L
            o45ResponseId = null
            publishEvent(ModelBestRealtimeEvent.SpokenEnd(null, reason))
        }

        private fun extractSpokenText(json: JsonObject): String? {
            val steps = json["steps"] as? JsonArray
            if (steps != null) {
                val sb = StringBuilder()
                for (item in steps) {
                    val obj = item as? JsonObject ?: continue
                    if (obj["kind"]?.jsonPrimitive?.contentOrNull == "text") {
                        obj["text"]?.jsonPrimitive?.contentOrNull?.let(sb::append)
                    }
                }
                if (sb.isNotEmpty()) return sb.toString()
            }
            return json["text"]?.jsonPrimitive?.contentOrNull
        }

        private fun decodeAudioDelta(b64: String?): ByteArray? {
            if (b64.isNullOrBlank()) return null
            val raw = try {
                Base64.getDecoder().decode(b64)
            } catch (_: IllegalArgumentException) {
                return null
            }
            if (o45Audio && o45DocumentedOutput) {
                // Documented O4.5 audio is raw little-endian 24 kHz mono float32.
                if (raw.size % 4 != 0) return null
                return ModelBestAudioCodec.float32BytesToPcm16(raw)
            }
            return ModelBestAudioCodec.decodeWavOrPcmChunkTo24kPcm16(
                chunk = raw,
                state = downWavState,
                defaultFloat32 = true,
            )
        }

        private fun sendJson(obj: JsonObject) {
            if (closed.get()) return
            val accepted = runCatching { webSocket?.send(obj.toString()) == true }.getOrDefault(false)
            if (!accepted && closed.compareAndSet(false, true)) {
                publishEvent(ModelBestRealtimeEvent.Error("实时语音连接发送失败"))
                webSocket?.cancel()
                shutdownInternals()
            }
        }

        // Fail the session explicitly if the bounded consumer queue cannot keep up.
        // Never silently discard tool requests, speech boundaries or audio chunks.
        private fun publishEvent(event: ModelBestRealtimeEvent) {
            val result = eventChannel.trySend(event)
            if (result.isFailure && !result.isClosed) {
                closed.set(true)
                eventChannel.close(IllegalStateException("Realtime event queue overflow"))
                webSocket?.cancel()
                shutdownInternals()
            }
        }

        private fun shutdownInternals() {
            queueFallbackJob?.cancel()
            unitTickerJob?.cancel()
            eventChannel.close()
            scope.cancel()
        }

        private companion object {
            const val FC_UNIT_INT16_BYTES = ModelBestAudioCodec.INPUT_SAMPLE_RATE_HZ * 2
        }
    }
}
