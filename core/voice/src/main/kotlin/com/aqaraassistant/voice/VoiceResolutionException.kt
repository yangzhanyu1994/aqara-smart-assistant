package com.aqaraassistant.voice

enum class VoiceResolutionFailure {
    LLM_AUTH,
    LLM_RATE_LIMIT,
    LLM_ERROR,
    MCP_DEVICE,
}

class VoiceResolutionException(
    val failure: VoiceResolutionFailure,
    message: String? = null,
    cause: Throwable? = null,
) : Exception(message ?: failure.name, cause)