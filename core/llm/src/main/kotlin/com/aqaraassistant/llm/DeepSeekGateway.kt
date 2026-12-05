package com.aqaraassistant.llm

import io.ktor.client.engine.HttpClientEngine

/** DeepSeek chat completions via the shared OpenAI-compatible streaming adapter. */
class DeepSeekGateway private constructor(
    private val delegate: OpenAiCompatibleGateway,
) : LlmGateway, AutoCloseable by delegate {

    constructor(apiKey: suspend () -> String?) : this(
        OpenAiCompatibleGateway(DEFAULT_COMPLETIONS_URL, apiKey),
    )

    internal constructor(apiKey: suspend () -> String?, engine: HttpClientEngine) : this(
        OpenAiCompatibleGateway(DEFAULT_COMPLETIONS_URL, apiKey, engine),
    )

    override fun stream(request: LlmRequest) = delegate.stream(request)

    private companion object {
        const val DEFAULT_COMPLETIONS_URL = "https://api.deepseek.com/chat/completions"
    }
}