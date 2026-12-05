package com.aqaraassistant.llm

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.accept
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.*

/**
 * OpenAI-style chat completions streaming adapter. No credential is captured at construction and nothing is logged.
 */
class OpenAiCompatibleGateway private constructor(
    private val completionsUrl: String,
    private val apiKey: suspend () -> String?,
    private val client: HttpClient,
) : LlmGateway, AutoCloseable {

    constructor(completionsUrl: String, apiKey: suspend () -> String?) : this(
        completionsUrl,
        apiKey,
        HttpClient(OkHttp) {
            configureOpenAiTransport()
            engine {
                config {
                    followRedirects(false)
                    followSslRedirects(false)
                    retryOnConnectionFailure(false)
                }
            }
        },
    )

    internal constructor(completionsUrl: String, apiKey: suspend () -> String?, engine: HttpClientEngine) :
        this(completionsUrl, apiKey, HttpClient(engine) { configureOpenAiTransport() })

    override fun close() = client.close()

    override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
        val requestBody = encodeOpenAiChat(request, completionsUrl.contains("deepseek", ignoreCase = true))
        val declaredTools = request.tools.mapTo(mutableSetOf()) { it.name }
        val key = try {
            apiKey()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw LlmException(LlmFailure.CREDENTIAL_UNAVAILABLE)
        }
        if (key == null || key.length !in 1..MAX_KEY_CHARS || !BEARER.matches(key)) {
            throw LlmException(LlmFailure.CREDENTIAL_UNAVAILABLE)
        }

        client.preparePost(completionsUrl) {
            contentType(ContentType.Application.Json)
            accept(ContentType.Text.EventStream)
            bearerAuth(key)
            setBody(requestBody)
        }.execute { response ->
            if (response.status.value !in 200..299) {
                throw LlmException(LlmFailure.HTTP_ERROR, response.status.value)
            }
            if (response.contentType()?.withoutParameters() != ContentType.Text.EventStream) badStream()
            val channel = response.body<ByteReadChannel>()
            val state = OpenAiTurnState(declaredTools)
            readEvents(channel) { event ->
                if (event == "[DONE]") {
                    state.finish().forEach { emit(it) }
                    false
                } else {
                    state.consume(event)?.let { emit(it) }
                    true
                }
            }
        }
    }.catch { failure ->
        when (failure) {
            is CancellationException, is LlmException -> throw failure
            is Exception -> throw LlmException(LlmFailure.TRANSPORT)
            else -> throw failure
        }
    }

    internal companion object {
        const val MAX_KEY_CHARS = 4096
        val BEARER = Regex("[A-Za-z0-9._~+/-]+=*")

        fun HttpClientConfig<*>.configureOpenAiTransport() {
            followRedirects = false
            expectSuccess = false
            install(HttpTimeout) {
                connectTimeoutMillis = 10_000
                socketTimeoutMillis = 45_000
                requestTimeoutMillis = 120_000
            }
        }
    }
}

private const val MAX_TOOLS = 32
private const val MAX_MESSAGES = 128
private const val MAX_REQUEST = 512 * 1024
private const val MAX_LINE = 64 * 1024
private const val MAX_EVENT = 128 * 1024
private const val MAX_STREAM = 2 * 1024 * 1024
private const val MAX_ARGUMENTS = 32 * 1024
private const val MAX_DEPTH = 48
private val NAME = Regex("[A-Za-z0-9_-]{1,64}")
private val CALL_ID = Regex("[A-Za-z0-9_-]{1,128}")

private fun badRequest(): Nothing = throw LlmException(LlmFailure.INVALID_REQUEST)
internal fun badStream(): Nothing = throw LlmException(LlmFailure.INVALID_STREAM)

internal fun encodeOpenAiChat(request: LlmRequest, includeDeepSeekThinkingDisabled: Boolean): String {
    if (request.model.isBlank() || request.model.length > 128 || request.messages.size !in 1..MAX_MESSAGES ||
        request.tools.size > MAX_TOOLS || request.tools.map { it.name }.toSet().size != request.tools.size
    ) badRequest()
    val pending = mutableSetOf<String>()
    val payload = buildJsonObject {
        put("model", request.model)
        put("stream", true)
        if (includeDeepSeekThinkingDisabled) {
            putJsonObject("thinking") { put("type", "disabled") }
        }
        putJsonArray("messages") {
            request.messages.forEach { message ->
                if (pending.isNotEmpty() && message !is LlmMessage.ToolResult) badRequest()
                add(buildJsonObject {
                    fun text(value: String) {
                        if (value.length > MAX_REQUEST) badRequest()
                        put("content", value)
                    }
                    when (message) {
                        is LlmMessage.System -> {
                            put("role", "system")
                            text(message.text)
                        }
                        is LlmMessage.User -> {
                            put("role", "user")
                            text(message.text)
                        }
                        is LlmMessage.Assistant -> {
                            put("role", "assistant")
                            message.text?.let { text(it) } ?: put("content", JsonNull)
                            if (message.proposals.size > MAX_TOOLS ||
                                (message.proposals.isEmpty() && message.text == null)
                            ) badRequest()
                            if (message.proposals.isNotEmpty()) putJsonArray("tool_calls") {
                                message.proposals.forEach { proposal ->
                                    if (!NAME.matches(proposal.name) || !CALL_ID.matches(proposal.callId) ||
                                        !pending.add(proposal.callId)
                                    ) badRequest()
                                    add(buildJsonObject {
                                        put("id", proposal.callId)
                                        put("type", "function")
                                        putJsonObject("function") {
                                            put("name", proposal.name)
                                            put("arguments", proposal.arguments.toString().also {
                                                if (it.length > MAX_ARGUMENTS) badRequest()
                                            })
                                        }
                                    })
                                }
                            }
                        }
                        is LlmMessage.ToolResult -> {
                            if (!pending.remove(message.callId)) badRequest()
                            put("role", "tool")
                            put("tool_call_id", message.callId)
                            text(message.text)
                        }
                    }
                })
            }
        }
        if (pending.isNotEmpty()) badRequest()
        if (request.tools.isNotEmpty()) putJsonArray("tools") {
            request.tools.forEach { spec ->
                if (!NAME.matches(spec.name) || spec.description.length > 4096) badRequest()
                add(buildJsonObject {
                    put("type", "function")
                    putJsonObject("function") {
                        put("name", spec.name)
                        put("description", spec.description)
                        put("parameters", spec.inputSchema)
                    }
                })
            }
        }
    }
    return payload.toString().also { if (it.encodeToByteArray().size > MAX_REQUEST) badRequest() }
}

internal suspend fun readEvents(channel: ByteReadChannel, consume: suspend (String) -> Boolean) {
    var total = 0
    var lines = 0
    val data = StringBuilder()
    while (true) {
        val line = try {
            channel.readUTF8Line(MAX_LINE)
        } catch (e: CancellationException) {
            throw e
        } catch (_: kotlinx.io.IOException) {
            throw LlmException(LlmFailure.TRANSPORT)
        } catch (_: Exception) {
            badStream()
        } ?: badStream()
        total += line.length + 1
        if (total > MAX_STREAM || ++lines > 32_768) badStream()
        if (line.isEmpty()) {
            if (data.isNotEmpty()) {
                val event = data.toString()
                data.clear()
                if (!consume(event)) return
            }
            continue
        }
        val colon = line.indexOf(':')
        val field = if (colon < 0) line else line.substring(0, colon)
        if (field == "event" && colon >= 0 && line.substring(colon + 1).trim() == "error") badStream()
        if (field != "data") continue
        val value = if (colon < 0) "" else line.substring(colon + 1).removePrefix(" ")
        if (data.length + value.length + 1 > MAX_EVENT) badStream()
        if (data.isNotEmpty()) data.append('\n')
        data.append(value)
    }
}

internal fun parseObject(raw: String): JsonObject {
    var depth = 0
    var quoted = false
    var escaped = false
    for (char in raw) {
        if (quoted) {
            when {
                escaped -> escaped = false
                char == '\\' -> escaped = true
                char == '"' -> quoted = false
            }
        } else when (char) {
            '"' -> quoted = true
            '{', '[' -> if (++depth > MAX_DEPTH) badStream()
            '}', ']' -> if (--depth < 0) badStream()
        }
    }
    return try {
        Json.parseToJsonElement(raw) as? JsonObject ?: badStream()
    } catch (_: IllegalArgumentException) {
        badStream()
    }
}

private fun JsonObject.string(key: String): String? = when (val value = this[key]) {
    null, JsonNull -> null
    is JsonPrimitive -> if (value.isString) value.content else badStream()
    else -> badStream()
}

private fun JsonObject.array(key: String): JsonArray? = when (val value = this[key]) {
    null, JsonNull -> null
    is JsonArray -> value
    else -> badStream()
}

private fun JsonObject.obj(key: String): JsonObject? = when (val value = this[key]) {
    null, JsonNull -> null
    is JsonObject -> value
    else -> badStream()
}

private fun JsonObject.index(): Int {
    val value = this["index"] as? JsonPrimitive ?: badStream()
    return if (value.isString) badStream() else value.intOrNull ?: badStream()
}

private class OpenAiTurnState(private val declaredTools: Set<String>) {
    private val proposals = sortedMapOf<Int, OpenAiPendingProposal>()
    private var reason: LlmFinishReason? = null

    fun consume(event: String): LlmEvent.TextDelta? {
        val root = parseObject(event)
        if (root["error"] != null && root["error"] != JsonNull) badStream()
        val choices = root.array("choices") ?: badStream()
        if (choices.isEmpty()) return null
        if (choices.size != 1 || reason != null) badStream()
        val choice = choices.single() as? JsonObject ?: badStream()
        if (choice.index() != 0) badStream()
        val delta = choice.obj("delta") ?: badStream()
        if (delta["server_tool_calls"]?.let { it != JsonNull } == true) badStream()
        delta.array("tool_calls")?.forEach {
            val part = it as? JsonObject ?: badStream()
            val index = part.index()
            if (index !in 0 until MAX_TOOLS || declaredTools.isEmpty()) badStream()
            proposals.getOrPut(index, ::OpenAiPendingProposal).append(part)
        }
        reason = when (choice.string("finish_reason")) {
            null -> null
            "stop" -> LlmFinishReason.STOP
            "tool_calls" -> LlmFinishReason.TOOL_CALLS
            "length" -> LlmFinishReason.LENGTH
            "content_filter" -> LlmFinishReason.FILTERED
            else -> LlmFinishReason.OTHER
        }
        return delta.string("content")?.takeIf { it.isNotEmpty() }?.let { LlmEvent.TextDelta(it) }
    }

    fun finish(): List<LlmEvent> {
        val reason = reason ?: badStream()
        if (reason != LlmFinishReason.TOOL_CALLS) {
            if (reason == LlmFinishReason.STOP && proposals.isNotEmpty()) badStream()
            return listOf(LlmEvent.Finished(reason))
        }
        if (proposals.isEmpty() || proposals.keys.toList() != proposals.indices()) badStream()
        val ids = mutableSetOf<String>()
        return proposals.values.map { pending ->
            val proposal = pending.build()
            if (proposal.name !in declaredTools || !ids.add(proposal.callId)) badStream()
            LlmEvent.ToolProposed(proposal)
        } + LlmEvent.Finished(reason)
    }

    private fun Map<Int, OpenAiPendingProposal>.indices() = (0 until size).toList()
}

private class OpenAiPendingProposal {
    private var id: String? = null
    private var name: String? = null
    private val arguments = StringBuilder()

    fun append(part: JsonObject) {
        if (part.string("type")?.let { it != "function" } == true) badStream()
        part.string("id")?.let {
            if (!CALL_ID.matches(it) || (id != null && id != it)) badStream()
            id = it
        }
        part.obj("function")?.let { function ->
            function.string("name")?.let {
                if (!NAME.matches(it) || (name != null && name != it)) badStream()
                name = it
            }
            function.string("arguments")?.let {
                if (arguments.length + it.length > MAX_ARGUMENTS) badStream()
                arguments.append(it)
            }
        }
    }

    fun build(): LlmToolProposal {
        val toolName = name ?: badStream()
        val raw = arguments.toString()
        val parsed = if (toolName == LocalLightIntentGate.TOOL_NAME) {
            LocalLightIntentGate.strictArguments(raw) ?: badStream()
        } else {
            parseObject(raw)
        }
        return LlmToolProposal(id ?: badStream(), toolName, parsed)
    }
}