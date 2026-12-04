package com.aqaraassistant.llm

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.accept
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.*

/** Second provider, text only. The official host is fixed, no redirects, no tool authority. */
class GeminiTextGateway private constructor(
    private val apiKey: suspend () -> String?,
    private val client: HttpClient,
) : LlmGateway, AutoCloseable {

    constructor(apiKey: suspend () -> String?) : this(apiKey, HttpClient(OkHttp) {
        configureGeminiTransport()
        engine {
            config {
                followRedirects(false)
                followSslRedirects(false)
                retryOnConnectionFailure(false)
            }
        }
    })

    internal constructor(apiKey: suspend () -> String?, engine: HttpClientEngine) :
        this(apiKey, HttpClient(engine) { configureGeminiTransport() })

    override fun close() = client.close()

    override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
        val body = encodeGeminiText(request)
        val key = try {
            apiKey()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            throw LlmException(LlmFailure.CREDENTIAL_UNAVAILABLE)
        }
        if (key == null || !geminiKey.matches(key)) throw LlmException(LlmFailure.CREDENTIAL_UNAVAILABLE)
        client.preparePost("https://generativelanguage.googleapis.com/v1beta/models/${request.model}:streamGenerateContent?alt=sse") {
            contentType(ContentType.Application.Json)
            accept(ContentType.Text.EventStream)
            header("x-goog-api-key", key)
            setBody(body)
        }.execute { response ->
            if (response.status.value !in 200..299) throw LlmException(LlmFailure.HTTP_ERROR, response.status.value)
            if (response.contentType()?.withoutParameters() != ContentType.Text.EventStream) invalidGemini()
            readEvents(response.body<ByteReadChannel>()) { payload ->
                val node = parseObject(payload)
                if ("error" in node) invalidGemini()
                val candidates = node["candidates"]?.let { it as? JsonArray ?: invalidGemini() } ?: JsonArray(emptyList())
                val feedback = node["promptFeedback"] as? JsonObject
                if ((feedback?.get("blockReason") as? JsonPrimitive)?.content?.let {
                    it != "BLOCK_REASON_UNSPECIFIED"
                } == true) {
                    if (candidates.isNotEmpty()) invalidGemini()
                    emit(LlmEvent.Finished(LlmFinishReason.FILTERED))
                    return@readEvents false
                }
                if (candidates.isEmpty()) return@readEvents true
                val candidate = candidates.singleOrNull() as? JsonObject ?: invalidGemini()
                val reason = candidate["finishReason"]?.let {
                    (it as? JsonPrimitive)?.takeIf { v -> v.isString }?.content ?: invalidGemini()
                }
                val finish = when (reason) {
                    null, "FINISH_REASON_UNSPECIFIED" -> null
                    "STOP" -> LlmFinishReason.STOP
                    "MAX_TOKENS" -> LlmFinishReason.LENGTH
                    "SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII" -> LlmFinishReason.FILTERED
                    else -> LlmFinishReason.OTHER
                }
                val content = candidate["content"]?.let { it as? JsonObject ?: invalidGemini() }
                val parts = content?.get("parts")?.let { it as? JsonArray ?: invalidGemini() }.orEmpty()
                if (parts.size > 64) invalidGemini()
                val deltas = parts.mapNotNull { item ->
                    val part = item as? JsonObject ?: invalidGemini()
                    if (part.keys.any { it in blockedPartKinds }) invalidGemini()
                    if (part["thought"] == JsonPrimitive(true)) null
                    else part["text"]?.let { (it as? JsonPrimitive)?.takeIf { v -> v.isString }?.content
                        ?: invalidGemini() }
                }
                if (finish == null || finish == LlmFinishReason.STOP || finish == LlmFinishReason.LENGTH) {
                    deltas.filter(String::isNotEmpty).forEach { emit(LlmEvent.TextDelta(it)) }
                }
                if (finish != null) emit(LlmEvent.Finished(finish))
                finish == null
            }
        }
    }.catch { failure ->
        when (failure) {
            is CancellationException, is LlmException -> throw failure
            is Exception -> throw LlmException(LlmFailure.TRANSPORT)
            else -> throw failure
        }
    }
}

private val blockedPartKinds = setOf("functionCall", "functionResponse", "executableCode",
    "codeExecutionResult", "inlineData", "fileData", "function_call", "function_response")
private val geminiKey = Regex("[A-Za-z0-9_-]{1,256}")
private val geminiModel = Regex("gemini-[a-z0-9][a-z0-9.-]{0,79}")
private fun invalidGemini(): Nothing = throw LlmException(LlmFailure.INVALID_STREAM)
private fun invalidTextRequest(): Nothing = throw LlmException(LlmFailure.INVALID_REQUEST)

private fun HttpClientConfig<*>.configureGeminiTransport() {
    followRedirects = false
    expectSuccess = false
    install(HttpTimeout) {
        connectTimeoutMillis = 10_000
        socketTimeoutMillis = 30_000
        requestTimeoutMillis = 90_000
    }
}

private fun encodeGeminiText(request: LlmRequest): String {
    if (!geminiModel.matches(request.model) || request.tools.isNotEmpty() || request.messages.size !in 1..32)
        invalidTextRequest()
    val system = request.messages.firstOrNull() as? LlmMessage.System
    val turns = if (system == null) request.messages else request.messages.drop(1)
    if (turns.none { it is LlmMessage.User } || turns.lastOrNull() !is LlmMessage.User) invalidTextRequest()
    fun segment(value: String): JsonObject {
        if (value.isBlank() || value.length > 12_000) invalidTextRequest()
        return buildJsonObject { put("text", value) }
    }
    return buildJsonObject {
        if (system != null) putJsonObject("systemInstruction") {
            putJsonArray("parts") { add(segment(system.text)) }
        }
        putJsonArray("contents") {
            for (turn in turns) {
                val (role, value) = when (turn) {
                    is LlmMessage.User -> "user" to turn.text
                    is LlmMessage.Assistant -> {
                        if (turn.proposals.isNotEmpty()) invalidTextRequest()
                        "model" to (turn.text ?: invalidTextRequest())
                    }
                    else -> invalidTextRequest()
                }
                add(buildJsonObject {
                    put("role", role)
                    putJsonArray("parts") { add(segment(value)) }
                })
            }
        }
        putJsonObject("generationConfig") { put("candidateCount", 1) }
    }.toString().also { if (it.encodeToByteArray().size > 96_000) invalidTextRequest() }
}
