package com.aqaraassistant.app.model

import com.aqaraassistant.llm.AnthropicMessagesGateway
import com.aqaraassistant.llm.GeminiTextGateway
import com.aqaraassistant.llm.LlmGateway
import com.aqaraassistant.llm.OpenAiCompatibleGateway

internal fun openTextModelGateway(
    profile: TextModelProfile,
    apiKey: suspend () -> String?,
): LlmGateway = when (profile.protocol) {
    TextModelProtocol.OPENAI_COMPATIBLE ->
        OpenAiCompatibleGateway(profile.endpoint, apiKey)
    TextModelProtocol.ANTHROPIC ->
        AnthropicMessagesGateway(profile.endpoint, apiKey)
    TextModelProtocol.GEMINI_NATIVE ->
        GeminiTextGateway(apiKey)
}

internal fun textModelSupportsTools(profile: TextModelProfile): Boolean =
    profile.protocol != TextModelProtocol.GEMINI_NATIVE