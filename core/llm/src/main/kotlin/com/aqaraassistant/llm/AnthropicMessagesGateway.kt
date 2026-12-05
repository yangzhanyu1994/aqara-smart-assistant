package com.aqaraassistant.llm

import com.aqaraassistant.llm.OpenAiCompatibleGateway.Companion.configureOpenAiTransport
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.accept
import io.ktor.client.request.header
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

/** Anthropic Messages API streaming adapter. Credentials are resolved per request; nothing is logged. */
class AnthropicMessagesGateway private constructor(
    private val messagesUrl: String,
    private val apiKey: suspend () -> String?,
    private val client: HttpClient,
) : LlmGateway, AutoCloseable {

    constructor(baseUrl: String, apiKey: suspend () -> String?) : this(
        normalizeMessagesUrl(baseUrl),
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

    internal constructor(baseUrl: String, apiKey: suspend () -> String?, engine: HttpClientEngine) : this(
        normalizeMessagesUrl(baseUrl),
        apiKey,
        HttpClient(engine) { configureOpenAiTransport() },
    )

    override fun close() = client.close()

    override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
        val declaredTools = request.tools.mapTo(mutableSetOf()) { it.name }
        val key = try {
            apiKey()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw LlmException(LlmFailure.CREDENTIAL_UNAVAILABLE)
        }
        if (key == null || key.length !in 1..OpenAiCompatibleGateway.MAX_KEY_CHARS ||
            !OpenAiCompatibleGateway.BEARER.matches(key)
        ) {
            throw LlmException(LlmFailure.CREDENTIAL_UNAVAILABLE)
        }
        val body = encodeAnthropicMessages(request)
        client.preparePost(messagesUrl) {
            contentType(ContentType.Application.Json)
            accept(ContentType.Text.EventStream)
            header("x-api-key", key)
            header("anthropic-version", ANTHROPIC_VERSION)
            setBody(body)
        }.execute { response ->
            if (response.status.value !in 200..299) {
                throw LlmException(LlmFailure.HTTP_ERROR, response.status.value)
            }
            if (response.contentType()?.withoutParameters() != ContentType.Text.EventStream) badStream()
            val state = AnthropicTurnState(declaredTools)
            readAnthropicEvents(response.body<ByteReadChannel>()) { payload ->
                when (val action = state.consume(payload)) {
                    AnthropicConsumeAction.Continue -> true
                    AnthropicConsumeAction.Stop -> false
                    is AnthropicConsumeAction.Emit -> {
                        emit(action.event)
                        true
                    }
                }
            }
            state.finish().forEach { emit(it) }
        }
    }.catch { failure ->
        when (failure) {
            is CancellationException, is LlmException -> throw failure
            is Exception -> throw LlmException(LlmFailure.TRANSPORT)
            else -> throw failure
        }
    }

    internal companion object {
        const val ANTHROPIC_VERSION = "2023-06-01"

        fun normalizeMessagesUrl(baseUrl: String): String {
            var trimmed = baseUrl.trim().trimEnd('/')
            if (trimmed.endsWith("/v1/messages", ignoreCase = true)) return trimmed
            if (trimmed.endsWith("/v1", ignoreCase = true)) return "$trimmed/messages"
            return "$trimmed/v1/messages"
        }
    }
}

private const val MAX_ANTHROPIC_OUTPUT = 8192
private val ANTHROPIC_TOOL_NAME = Regex("[a-zA-Z0-9_-]{1,64}")
private val ANTHROPIC_TOOL_ID = Regex("[a-zA-Z0-9_-]{1,128}")

private sealed interface AnthropicConsumeAction {
    data object Continue : AnthropicConsumeAction
    data object Stop : AnthropicConsumeAction
    data class Emit(val event: LlmEvent) : AnthropicConsumeAction
}

private fun encodeAnthropicMessages(request: LlmRequest): String {
    if (request.model.isBlank() || request.model.length > 128) badRequest()
    var system: String? = null
    val messages = mutableListOf<JsonObject>()
    val pending = mutableSetOf<String>()
    for (message in request.messages) {
        if (pending.isNotEmpty() && message !is LlmMessage.ToolResult) badRequest()
        when (message) {
            is LlmMessage.System -> {
                if (system != null) badRequest()
                system = message.text
            }
            is LlmMessage.User -> messages += buildJsonObject {
                put("role", "user")
                put("content", message.text)
            }
            is LlmMessage.Assistant -> {
                val blocks = buildJsonArray {
                    message.text?.takeIf { it.isNotEmpty() }?.let {
                        add(buildJsonObject {
                            put("type", "text")
                            put("text", it)
                        })
                    }
                    message.proposals.forEach { proposal ->
                        if (!ANTHROPIC_TOOL_NAME.matches(proposal.name) ||
                            !ANTHROPIC_TOOL_ID.matches(proposal.callId) ||
                            !pending.add(proposal.callId)
                        ) badRequest()
                        add(buildJsonObject {
                            put("type", "tool_use")
                            put("id", proposal.callId)
                            put("name", proposal.name)
                            put("input", proposal.arguments)
                        })
                    }
                }
                if (blocks.isEmpty()) badRequest()
                messages += buildJsonObject {
                    put("role", "assistant")
                    put("content", blocks)
                }
            }
            is LlmMessage.ToolResult -> {
                if (!pending.remove(message.callId)) badRequest()
                messages += buildJsonObject {
                    put("role", "user")
                    putJsonArray("content") {
                        add(buildJsonObject {
                            put("type", "tool_result")
                            put("tool_use_id", message.callId)
                            put("content", message.text)
                        })
                    }
                }
            }
        }
    }
    if (pending.isNotEmpty() || messages.isEmpty()) badRequest()
    if (request.tools.size > 32 || request.tools.map { it.name }.toSet().size != request.tools.size) badRequest()

    return buildJsonObject {
        put("model", request.model)
        put("stream", true)
        put("max_tokens", MAX_ANTHROPIC_OUTPUT)
        system?.let { put("system", it) }
        put("messages", JsonArray(messages))
        if (request.tools.isNotEmpty()) putJsonArray("tools") {
            request.tools.forEach { tool ->
                if (!ANTHROPIC_TOOL_NAME.matches(tool.name) || tool.description.length > 4096) badRequest()
                add(buildJsonObject {
                    put("name", tool.name)
                    put("description", tool.description)
                    put("input_schema", tool.inputSchema)
                })
            }
        }
    }.toString()
}

private suspend fun readAnthropicEvents(channel: ByteReadChannel, consume: suspend (JsonObject) -> Boolean) {
    var total = 0
    var lines = 0
    val data = StringBuilder()
    while (true) {
        val line = try {
            channel.readUTF8Line(64 * 1024)
        } catch (e: CancellationException) {
            throw e
        } catch (_: kotlinx.io.IOException) {
            throw LlmException(LlmFailure.TRANSPORT)
        } catch (_: Exception) {
            badStream()
        } ?: badStream()
        total += line.length + 1
        if (total > 2 * 1024 * 1024 || ++lines > 32_768) badStream()
        if (line.isEmpty()) {
            if (data.isNotEmpty()) {
                val payload = parseObject(data.toString())
                data.clear()
                if (payload["type"]?.let { it as? JsonPrimitive }?.content == "error") badStream()
                if (!consume(payload)) return
            }
            continue
        }
        val colon = line.indexOf(':')
        val field = if (colon < 0) line else line.substring(0, colon)
        if (field == "event" && colon >= 0 && line.substring(colon + 1).trim() == "error") badStream()
        if (field != "data") continue
        val value = if (colon < 0) "" else line.substring(colon + 1).removePrefix(" ")
        if (data.length + value.length + 1 > 128 * 1024) badStream()
        if (data.isNotEmpty()) data.append('\n')
        data.append(value)
    }
}

private class AnthropicTurnState(private val declaredTools: Set<String>) {
    private val toolBlocks = sortedMapOf<Int, AnthropicPendingTool>()
    private var stopReason: LlmFinishReason? = null
    private var finished = false

    fun consume(payload: JsonObject): AnthropicConsumeAction {
        when (payload.string("type")) {
            "message_start", "content_block_stop", "ping" -> return AnthropicConsumeAction.Continue
            "content_block_start" -> {
                val index = payload.indexField("index")
                val block = payload.obj("content_block") ?: badStream()
                if (block.string("type") == "tool_use") {
                    if (index !in 0 until 32 || declaredTools.isEmpty()) badStream()
                    val id = block.string("id") ?: badStream()
                    val name = block.string("name") ?: badStream()
                    if (!ANTHROPIC_TOOL_ID.matches(id) || !ANTHROPIC_TOOL_NAME.matches(name) ||
                        name !in declaredTools
                    ) badStream()
                    toolBlocks[index] = AnthropicPendingTool(id, name)
                }
                return AnthropicConsumeAction.Continue
            }
            "content_block_delta" -> {
                val index = payload.indexField("index")
                val delta = payload.obj("delta") ?: badStream()
                when (delta.string("type")) {
                    "text_delta" -> {
                        val text = delta.string("text") ?: badStream()
                        if (text.isNotEmpty()) return AnthropicConsumeAction.Emit(LlmEvent.TextDelta(text))
                    }
                    "input_json_delta" -> {
                        val partial = delta.string("partial_json") ?: badStream()
                        toolBlocks[index]?.append(partial) ?: badStream()
                    }
                    else -> badStream()
                }
                return AnthropicConsumeAction.Continue
            }
            "message_delta" -> {
                val delta = payload.obj("delta") ?: badStream()
                stopReason = when (delta.string("stop_reason")) {
                    null -> stopReason
                    "end_turn" -> LlmFinishReason.STOP
                    "tool_use" -> LlmFinishReason.TOOL_CALLS
                    "max_tokens" -> LlmFinishReason.LENGTH
                    else -> LlmFinishReason.OTHER
                }
                return AnthropicConsumeAction.Continue
            }
            "message_stop" -> {
                finished = true
                return AnthropicConsumeAction.Stop
            }
            else -> badStream()
        }
    }

    fun finish(): List<LlmEvent> {
        if (!finished) badStream()
        val reason = stopReason ?: badStream()
        if (reason != LlmFinishReason.TOOL_CALLS) {
            if (reason == LlmFinishReason.STOP && toolBlocks.isNotEmpty()) badStream()
            return listOf(LlmEvent.Finished(reason))
        }
        if (toolBlocks.isEmpty()) badStream()
        return toolBlocks.toSortedMap().values.map { LlmEvent.ToolProposed(it.build()) } + LlmEvent.Finished(reason)
    }
}

private class AnthropicPendingTool(
    private val id: String,
    private val name: String,
) {
    private val input = StringBuilder()

    fun append(partial: String) {
        if (input.length + partial.length > 32 * 1024) badRequest()
        input.append(partial)
    }

    fun build(): LlmToolProposal {
        val raw = if (input.isEmpty()) "{}" else input.toString()
        val parsed = if (name == LocalLightIntentGate.TOOL_NAME) {
            LocalLightIntentGate.strictArguments(raw) ?: badStream()
        } else {
            parseObject(raw)
        }
        return LlmToolProposal(id, name, parsed)
    }
}

private fun JsonObject.string(key: String): String? = when (val value = this[key]) {
    null, JsonNull -> null
    is JsonPrimitive -> if (value.isString) value.content else badStream()
    else -> badStream()
}

private fun JsonObject.obj(key: String): JsonObject? = when (val value = this[key]) {
    null, JsonNull -> null
    is JsonObject -> value
    else -> badStream()
}

private fun JsonObject.indexField(key: String): Int {
    val value = this[key] as? JsonPrimitive ?: badStream()
    return if (value.isString) badStream() else value.intOrNull ?: badStream()
}

private fun badRequest(): Nothing = throw LlmException(LlmFailure.INVALID_REQUEST)