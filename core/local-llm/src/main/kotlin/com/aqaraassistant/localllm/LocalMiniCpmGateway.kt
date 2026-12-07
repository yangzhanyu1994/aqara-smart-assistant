package com.aqaraassistant.localllm

import com.aqaraassistant.llm.LlmCapabilities
import com.aqaraassistant.llm.LlmEvent
import com.aqaraassistant.llm.LlmException
import com.aqaraassistant.llm.LlmFailure
import com.aqaraassistant.llm.LlmFinishReason
import com.aqaraassistant.llm.LlmGateway
import com.aqaraassistant.llm.LlmMessage
import com.aqaraassistant.llm.LlmRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 端侧 MiniCPM 本地模型 Gateway，严格实现统一 LlmGateway 接口。
 * - 支持流式文本与 `<function>` 工具调用解析；
 * - 协程取消同步中止原生 C++ 解码循环；
 * - 采集 TTFT / Total / Token/s 供真机评测与 UI 展示。
 */
class LocalMiniCpmGateway(
    private val modelSpec: LocalModelSpec,
    private val engine: LocalInferenceEngine,
    private val generationConfig: LocalGenerationConfig = LocalGenerationConfig(),
    private val contextTokens: Int = 4096,
    private val onStatsRecorded: (LocalInferenceStats) -> Unit = {},
) : LlmGateway {

    override val capabilities: LlmCapabilities = LlmCapabilities(
        supportsTools = modelSpec.supportsTools,
        supportsVision = modelSpec.supportsVision,
        isLocal = true,
        maxContextTokens = contextTokens,
    )

    override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
        if (!engine.isLoaded) {
            throw LlmException(LlmFailure.MODEL_NOT_READY)
        }
        val hasImages = request.messages.any { it is LlmMessage.User && it.images.isNotEmpty() }
        if (hasImages && !capabilities.supportsVision) {
            throw LlmException(LlmFailure.INVALID_REQUEST)
        }
        val prompt = MiniCpmPromptFormatter.format(request, enableThinking = false)
        val filter = MiniCpmStreamFilter()
        val startedAt = System.currentTimeMillis()
        var firstTokenAt: Long? = null

        val result = try {
            withTimeoutOrNull(generationConfig.timeoutMs) {
                engine.generate(prompt, generationConfig) { piece ->
                    if (firstTokenAt == null && piece.isNotEmpty()) {
                        firstTokenAt = System.currentTimeMillis()
                    }
                    val visibleDelta = filter.feed(piece)
                    if (!visibleDelta.isNullOrEmpty()) {
                        emit(LlmEvent.TextDelta(visibleDelta))
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            engine.cancelGeneration()
            throw cancelled
        }

        if (result == null) {
            engine.cancelGeneration()
            throw LlmException(LlmFailure.TIMEOUT)
        }

        result.exceptionOrNull()?.let { err ->
            if (err is LocalContextExceededException) {
                throw LlmException(LlmFailure.CONTEXT_EXCEEDED)
            }
            throw LlmException(LlmFailure.LOCAL_INFERENCE_FAILED)
        }

        val generatedCount = result.getOrDefault(0)
        val totalMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
        val ttftMs = (firstTokenAt ?: System.currentTimeMillis()) - startedAt
        val tps = generatedCount * 1000f / totalMs.toFloat()
        onStatsRecorded(
            LocalInferenceStats(
                modelId = modelSpec.id,
                ttftMs = ttftMs.coerceAtLeast(0L),
                totalMs = totalMs,
                generatedTokens = generatedCount,
                tokensPerSecond = tps,
            ),
        )

        val parsed = MiniCpmOutputParser.parse(filter.rawText(), request.tools)
        if (parsed.proposals.isNotEmpty()) {
            for (proposal in parsed.proposals) {
                emit(LlmEvent.ToolProposed(proposal))
            }
            emit(LlmEvent.Finished(LlmFinishReason.TOOL_CALLS))
        } else {
            emit(LlmEvent.Finished(LlmFinishReason.STOP))
        }
    }
}
