package com.aqaraassistant.voice

import java.io.EOFException
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink

fun interface DoubaoTtsApiKeyProvider {
    /** Resolves the new-console X-Api-Key for this attempt, without persisting it in the adapter. */
    suspend fun get(): String?
}

enum class DoubaoTtsFailure {
    INVALID_INPUT, MISSING_CREDENTIALS, HTTP, SERVICE, PROTOCOL, TIMEOUT, TRANSPORT,
}

class DoubaoTtsException internal constructor(val reason: DoubaoTtsFailure) :
    RuntimeException("Doubao TTS failed: ${reason.name}")

/** Volcengine V3 single-input streaming SSE. No request is made at construction. */
class DoubaoStreamingTts internal constructor(
    endpoint: String,
    private val speaker: String,
    private val keys: DoubaoTtsApiKeyProvider,
    private val transport: DoubaoSseTransport,
    private val timeoutMs: Long,
) : StreamingTts {
    init {
        require(endpoint == OFFICIAL_ENDPOINT) { "Use the exact official Doubao TTS SSE endpoint" }
        require(speaker.isNotBlank()) { "An authorized Doubao 2.0 speaker must be configured" }
        require(timeoutMs > 0) { "A positive TTS timeout is required" }
    }

    /** Explicitly selects the paid remote transport; do not call as an automatic fallback. */
    constructor(endpoint: String, speaker: String, keys: DoubaoTtsApiKeyProvider) :
        this(endpoint, speaker, keys, OkHttpDoubaoSseTransport(), 30_000)

    /**
     * Each collection is a new synthesis attempt. Frames contain the service's raw PCM bytes
     * in order, at [SAMPLE_RATE_HZ]. They are not encoded audio files. Do not retry this Flow.
     */
    override fun synthesize(text: String): Flow<AudioFrame> = channelFlow {
        if (text.isBlank() || text.length > MAX_TEXT_BYTES ||
            text.encodeToByteArray().size > MAX_TEXT_BYTES
        ) {
            fail(DoubaoTtsFailure.INVALID_INPUT)
        }
        try {
            val completed = withTimeoutOrNull(timeoutMs) {
                val key = try {
                    keys.get()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    fail(DoubaoTtsFailure.MISSING_CREDENTIALS)
                }
                if (key.isNullOrEmpty() || key.any { it !in '!'..'~' }) {
                    fail(DoubaoTtsFailure.MISSING_CREDENTIALS)
                }
                val payload = buildJsonObject {
                    put("req_params", buildJsonObject {
                        put("text", text)
                        put("speaker", speaker)
                        put("audio_params", buildJsonObject {
                            put("format", "pcm")
                            put("sample_rate", SAMPLE_RATE_HZ)
                        })
                    })
                }
                val request = Request.Builder()
                    .url(OFFICIAL_ENDPOINT)
                    .header("Accept", "text/event-stream")
                    .header("X-Api-Key", key)
                    .header("X-Api-Resource-Id", "seed-tts-2.0")
                    .header("X-Api-Request-Id", UUID.randomUUID().toString())
                    .post(NonReplayableJson(payload.toString().encodeToByteArray()))
                    .build()
                currentCoroutineContext().ensureActive()
                var terminalSeen = false
                transport.post(request) { status, contentType, readLine ->
                    if (status !in 200..299) fail(DoubaoTtsFailure.HTTP)
                    if (!contentType.substringBefore(';').trim().equals("text/event-stream", true)) {
                        fail(DoubaoTtsFailure.PROTOCOL)
                    }
                    readEvents(readLine) { send(AudioFrame(it)) }
                    terminalSeen = true
                }
                if (!terminalSeen) fail(DoubaoTtsFailure.PROTOCOL)
                true
            }
            if (completed == null) fail(DoubaoTtsFailure.TIMEOUT)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (safe: DoubaoTtsException) {
            throw safe
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            fail(DoubaoTtsFailure.TRANSPORT)
        }
    }.buffer(0)

    companion object {
        // https://docs.volcengine.com/docs/doubao-voice/http-chunked-sse-unidirectional-streaming-v3
        const val OFFICIAL_ENDPOINT = "https://openspeech.bytedance.com/api/v3/tts/unidirectional/sse"
        const val SAMPLE_RATE_HZ = 24_000
        private const val MAX_TEXT_BYTES = 4_096 // Application limit, not a provider guarantee.
    }
}

internal fun interface DoubaoSseTransport {
    /** Invoke consume once with a request-scoped, bounded SSE line reader; close on return/cancellation. */
    suspend fun post(
        request: Request,
        consume: suspend (status: Int, contentType: String, readLine: suspend () -> String?) -> Unit,
    )
}

private class NonReplayableJson(private val payload: ByteArray) : RequestBody() {
    override fun contentType(): MediaType = "application/json; charset=utf-8".toMediaType()
    override fun contentLength(): Long = payload.size.toLong()
    override fun isOneShot(): Boolean = true
    override fun writeTo(sink: BufferedSink) {
        sink.write(payload)
    }
}

private const val MAX_EVENT_CHARS = 512 * 1024

private class OkHttpDoubaoSseTransport : DoubaoSseTransport {
    private val client = OkHttpClient.Builder()
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .build()

    override suspend fun post(
        request: Request,
        consume: suspend (Int, String, suspend () -> String?) -> Unit,
    ) {
        coroutineScope {
            val call = client.newCall(request)
            val worker = async(Dispatchers.IO) {
                call.execute().use { response ->
                    val source = response.body?.source() ?: fail(DoubaoTtsFailure.PROTOCOL)
                    consume(response.code, response.header("Content-Type").orEmpty()) {
                        if (source.exhausted()) {
                            null
                        } else {
                            try {
                                source.readUtf8LineStrict(MAX_EVENT_CHARS.toLong())
                            } catch (_: EOFException) {
                                // Includes overlong lines and truncated responses.
                                fail(DoubaoTtsFailure.PROTOCOL)
                            }
                        }
                    }
                }
            }
            try {
                worker.await()
            } finally {
                // Unblock a socket read on interruption before the scope joins the worker.
                call.cancel()
            }
        }
    }
}

private suspend fun readEvents(readLine: suspend () -> String?, audio: suspend (ByteArray) -> Unit) {
    val data = StringBuilder()
    var event: String? = null
    var audioSeen = false
    var first = true
    while (true) {
        currentCoroutineContext().ensureActive()
        val next = readLine() ?: fail(DoubaoTtsFailure.PROTOCOL)
        if (next.length > MAX_EVENT_CHARS) fail(DoubaoTtsFailure.PROTOCOL)
        val line = if (first) next.removePrefix("\uFEFF") else next
        first = false
        if (line.isEmpty()) {
            if (event == "151" || event == "153") fail(DoubaoTtsFailure.SERVICE)
            if (data.isNotEmpty()) {
                val json = try {
                    Json.parseToJsonElement(data.toString()) as? JsonObject
                } catch (_: IllegalArgumentException) {
                    null
                } ?: fail(DoubaoTtsFailure.PROTOCOL)
                val code = (json["code"] as? JsonPrimitive)
                    ?.takeUnless { it.isString }?.intOrNull ?: fail(DoubaoTtsFailure.PROTOCOL)
                val responseAudio = json["data"]
                when {
                    code == 20000000 -> {
                        if (!audioSeen || responseAudio != JsonNull) fail(DoubaoTtsFailure.PROTOCOL)
                        return
                    }
                    code != 0 -> fail(DoubaoTtsFailure.SERVICE)
                    event == "152" -> fail(DoubaoTtsFailure.PROTOCOL)
                    responseAudio == JsonNull -> Unit
                    responseAudio is JsonPrimitive && responseAudio.isString -> {
                        val frame = try {
                            Base64.getDecoder().decode(responseAudio.content)
                        } catch (_: IllegalArgumentException) {
                            fail(DoubaoTtsFailure.PROTOCOL)
                        }
                        if (frame.isNotEmpty()) {
                            audioSeen = true
                            audio(frame)
                        }
                    }
                    else -> fail(DoubaoTtsFailure.PROTOCOL)
                }
            }
            data.clear()
            event = null
        } else if (!line.startsWith(':')) {
            val field = line.substringBefore(':')
            val value = line.substringAfter(':', "").removePrefix(" ")
            when (field) {
                "event" -> event = value
                "data" -> {
                    if (data.length + value.length + 1 > MAX_EVENT_CHARS) fail(DoubaoTtsFailure.PROTOCOL)
                    data.append(value).append('\n')
                }
            }
        }
    }
}

private fun fail(reason: DoubaoTtsFailure): Nothing = throw DoubaoTtsException(reason)
