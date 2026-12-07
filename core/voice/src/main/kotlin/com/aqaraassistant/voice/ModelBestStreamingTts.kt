package com.aqaraassistant.voice

import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink

/**
 * 面壁智能（ModelBest）`POST /v1/audio/speech` 流式语音合成适配器。
 * - 默认模型 `VoxCPM2`，请求 SSE 返回 `speech.audio.delta` / `speech.audio.done`；
 * - 将 Base64 WAV/PCM 分片统一解码重采样为 24 kHz 单声道 16-bit PCM，直接接入现有 `VoiceHost` 播报管线。
 */
class ModelBestStreamingTts internal constructor(
    private val endpoint: String,
    private val model: String,
    private val voice: String,
    private val stylePrefix: String,
    private val keys: DoubaoTtsApiKeyProvider,
    private val transport: DoubaoSseTransport,
    private val timeoutMs: Long,
) : StreamingTts {
    init {
        require(endpoint.startsWith("https://") || endpoint.startsWith("http://")) {
            "ModelBest TTS endpoint must be HTTP(S)"
        }
        require(model.isNotBlank()) { "ModelBest TTS model ID is required" }
        require(timeoutMs > 0) { "A positive TTS timeout is required" }
    }

    constructor(
        keys: DoubaoTtsApiKeyProvider,
        model: String = DEFAULT_MODEL,
        voice: String = DEFAULT_VOICE,
        stylePrefix: String = "",
        endpoint: String = OFFICIAL_ENDPOINT,
    ) : this(
        endpoint = endpoint,
        model = model,
        voice = voice,
        stylePrefix = stylePrefix,
        keys = keys,
        transport = OkHttpDoubaoSseTransport(),
        timeoutMs = 35_000L,
    )

    override fun synthesize(text: String): Flow<AudioFrame> = channelFlow {
        val cleanText = text.trim()
        if (cleanText.isEmpty() || cleanText.encodeToByteArray().size > MAX_TEXT_BYTES) {
            failModelBestTts(DoubaoTtsFailure.INVALID_INPUT)
        }
        val effectiveInput = if (stylePrefix.isNotBlank() && !cleanText.startsWith("(") && !cleanText.startsWith("（")) {
            "${stylePrefix.trim()}$cleanText"
        } else {
            cleanText
        }
        try {
            val completed = withTimeoutOrNull(timeoutMs) {
                val key = try {
                    keys.get()?.trim()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failModelBestTts(DoubaoTtsFailure.MISSING_CREDENTIALS)
                }
                if (key.isNullOrEmpty() || key.any { it !in '!'..'~' }) {
                    failModelBestTts(DoubaoTtsFailure.MISSING_CREDENTIALS)
                }
                val payload = buildJsonObject {
                    put("model", model)
                    put("input", effectiveInput)
                    put("voice", voice.ifBlank { DEFAULT_VOICE })
                    put("response_format", "wav")
                    put("stream", true)
                }
                val request = Request.Builder()
                    .url(endpoint)
                    .header("Authorization", "Bearer $key")
                    .header("Accept", "text/event-stream")
                    .post(JsonOneShotBody(payload.toString().encodeToByteArray()))
                    .build()
                currentCoroutineContext().ensureActive()
                val wavState = ModelBestAudioCodec.WavStreamState()
                var audioSeen = false
                transport.post(request) { status, contentType, readLine ->
                    when (status) {
                        in 200..299 -> Unit
                        401, 403 -> failModelBestTts(DoubaoTtsFailure.MISSING_CREDENTIALS)
                        429, in 500..599 -> failModelBestTts(DoubaoTtsFailure.SERVICE)
                        else -> failModelBestTts(DoubaoTtsFailure.HTTP)
                    }
                    if (!contentType.substringBefore(';').trim().equals("text/event-stream", ignoreCase = true)) {
                        failModelBestTts(DoubaoTtsFailure.PROTOCOL)
                    }
                    readModelBestSse(readLine) { pcm24k ->
                        if (pcm24k.isNotEmpty()) {
                            audioSeen = true
                            send(AudioFrame(pcm24k))
                        }
                    }
                    // 上述回调传入 raw chunk；若读流未收到音频则按协议失败处理
                    Unit
                }
                if (!audioSeen) failModelBestTts(DoubaoTtsFailure.PROTOCOL)
                true
            }
            if (completed == null) failModelBestTts(DoubaoTtsFailure.TIMEOUT)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (safe: DoubaoTtsException) {
            throw safe
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            failModelBestTts(DoubaoTtsFailure.TRANSPORT)
        }
    }.buffer(0)

    private suspend fun readModelBestSse(
        readLine: suspend () -> String?,
        onPcm24k: suspend (ByteArray) -> Unit,
    ) {
        val data = StringBuilder()
        var eventName: String? = null
        val wavState = ModelBestAudioCodec.WavStreamState()
        var firstLine = true

        suspend fun flushEvent(): Boolean {
            if (data.isEmpty()) {
                eventName = null
                return false
            }
            val rawJson = data.toString().trim()
            data.clear()
            val curEvent = eventName
            eventName = null
            if (rawJson == "[DONE]") return true

            val json = try {
                Json.parseToJsonElement(rawJson) as? JsonObject
            } catch (_: IllegalArgumentException) {
                null
            } ?: failModelBestTts(DoubaoTtsFailure.PROTOCOL)

            val type = (json["type"] as? JsonPrimitive)?.contentOrNull ?: curEvent.orEmpty()
            return when (type) {
                "speech.audio.delta" -> {
                    val b64 = json["audio"]?.jsonPrimitive?.contentOrNull
                        ?: failModelBestTts(DoubaoTtsFailure.PROTOCOL)
                    val decoded = try {
                        Base64.getDecoder().decode(b64)
                    } catch (_: IllegalArgumentException) {
                        failModelBestTts(DoubaoTtsFailure.PROTOCOL)
                    }
                    val pcm24k = ModelBestAudioCodec.decodeWavOrPcmChunkTo24kPcm16(
                        chunk = decoded,
                        state = wavState,
                        defaultFloat32 = false,
                    )
                    if (pcm24k.isNotEmpty()) {
                        onPcm24k(pcm24k)
                    }
                    false
                }
                "speech.audio.done" -> true
                "error" -> failModelBestTts(DoubaoTtsFailure.SERVICE)
                else -> {
                    if (json["error"] != null) failModelBestTts(DoubaoTtsFailure.SERVICE)
                    false
                }
            }
        }

        while (true) {
            currentCoroutineContext().ensureActive()
            val next = readLine()
            if (next == null) {
                flushEvent()
                return
            }
            if (next.length > MAX_SSE_LINE_CHARS) failModelBestTts(DoubaoTtsFailure.PROTOCOL)
            val line = if (firstLine) next.removePrefix("\uFEFF") else next
            firstLine = false
            if (line.isEmpty()) {
                if (flushEvent()) return
            } else if (!line.startsWith(':')) {
                val field = line.substringBefore(':')
                val value = line.substringAfter(':', "").removePrefix(" ")
                when (field) {
                    "event" -> eventName = value.trim()
                    "data" -> {
                        if (data.length + value.length + 1 > MAX_SSE_LINE_CHARS) {
                            failModelBestTts(DoubaoTtsFailure.PROTOCOL)
                        }
                        data.append(value).append('\n')
                    }
                }
            }
        }
    }

    private class JsonOneShotBody(private val payload: ByteArray) : RequestBody() {
        override fun contentType(): MediaType = "application/json; charset=utf-8".toMediaType()
        override fun contentLength(): Long = payload.size.toLong()
        override fun isOneShot(): Boolean = true
        override fun writeTo(sink: BufferedSink) {
            sink.write(payload)
        }
    }

    companion object {
        const val OFFICIAL_ENDPOINT = "https://api.modelbest.cn/v1/audio/speech"
        const val DEFAULT_MODEL = "VoxCPM2"
        const val DEFAULT_VOICE = "default"
        private const val MAX_TEXT_BYTES = 4_096
        private const val MAX_SSE_LINE_CHARS = 1024 * 1024
    }
}

private fun failModelBestTts(reason: DoubaoTtsFailure): Nothing = throw DoubaoTtsException(reason)
