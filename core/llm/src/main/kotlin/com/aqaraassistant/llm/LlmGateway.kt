package com.aqaraassistant.llm

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonObject

/** Streams one remote inference turn. Cancellation ends the turn; no tool is executed here. */
interface LlmGateway {
    fun stream(request: LlmRequest): Flow<LlmEvent>
}

data class LlmRequest(
    val model: String,
    val messages: List<LlmMessage>,
    val tools: List<LlmToolDefinition> = emptyList(),
)

sealed interface LlmMessage {
    data class System(val text: String) : LlmMessage
    data class User(val text: String) : LlmMessage
    data class Assistant(val text: String?, val proposals: List<LlmToolProposal> = emptyList()) : LlmMessage
    data class ToolResult(val callId: String, val text: String) : LlmMessage
}

data class LlmToolDefinition(val name: String, val description: String, val inputSchema: JsonObject)

/** Untrusted model output. The host must authorize the action and validate its input schema. */
data class LlmToolProposal(val callId: String, val name: String, val arguments: JsonObject)

sealed interface LlmEvent {
    data class TextDelta(val text: String) : LlmEvent
    data class ToolProposed(val proposal: LlmToolProposal) : LlmEvent
    data class Finished(val reason: LlmFinishReason) : LlmEvent
}

enum class LlmFinishReason { STOP, TOOL_CALLS, LENGTH, FILTERED, OTHER }

enum class LlmFailure { INVALID_REQUEST, CREDENTIAL_UNAVAILABLE, HTTP_ERROR, INVALID_STREAM, TRANSPORT }

/** Deliberately excludes raw request/response, upstream error text, and transport causes. */
class LlmException internal constructor(
    val failure: LlmFailure,
    val httpStatus: Int? = null,
) : RuntimeException("LLM request failed: " + failure.name + (httpStatus?.let { " (HTTP " + it + ")" } ?: ""))
