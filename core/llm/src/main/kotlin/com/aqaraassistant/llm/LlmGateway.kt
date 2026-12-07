package com.aqaraassistant.llm

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonObject

/** 端侧或云端模型的能力声明，不得假定所有模型都支持多模态或工具调用。 */
data class LlmCapabilities(
    val supportsTools: Boolean = true,
    val supportsVision: Boolean = false,
    val isLocal: Boolean = false,
    val maxContextTokens: Int = 8192,
)

/** 用户消息携带的图像附件（仅内存中传递，toString 严格脱敏）。 */
data class LlmImageAttachment(
    val mimeType: String,
    val bytes: ByteArray,
    val width: Int = 0,
    val height: Int = 0,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LlmImageAttachment) return false
        return mimeType == other.mimeType && width == other.width && height == other.height &&
            bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = mimeType.hashCode()
        result = 31 * result + bytes.contentHashCode()
        result = 31 * result + width
        result = 31 * result + height
        return result
    }

    override fun toString(): String = "LlmImageAttachment(mimeType=$mimeType, bytes=${bytes.size})"
}

/** Streams one remote or local inference turn. Cancellation ends the turn; no tool is executed here. */
interface LlmGateway {
    val capabilities: LlmCapabilities get() = LlmCapabilities()

    fun stream(request: LlmRequest): Flow<LlmEvent>
}

data class LlmRequest(
    val model: String,
    val messages: List<LlmMessage>,
    val tools: List<LlmToolDefinition> = emptyList(),
)

sealed interface LlmMessage {
    data class System(val text: String) : LlmMessage
    data class User(val text: String, val images: List<LlmImageAttachment> = emptyList()) : LlmMessage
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

enum class LlmFailure {
    INVALID_REQUEST,
    CREDENTIAL_UNAVAILABLE,
    HTTP_ERROR,
    INVALID_STREAM,
    TRANSPORT,
    MODEL_NOT_READY,
    LOCAL_INFERENCE_FAILED,
    CONTEXT_EXCEEDED,
    TIMEOUT,
}

/** Deliberately excludes raw request/response, upstream error text, and transport causes. */
class LlmException(
    val failure: LlmFailure,
    val httpStatus: Int? = null,
) : RuntimeException("LLM request failed: " + failure.name + (httpStatus?.let { " (HTTP " + it + ")" } ?: ""))
