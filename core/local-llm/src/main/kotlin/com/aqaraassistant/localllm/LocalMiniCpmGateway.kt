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
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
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
    private val onErrorRecorded: (String) -> Unit = {},
) : LlmGateway {

    override val capabilities: LlmCapabilities = LlmCapabilities(
        supportsTools = modelSpec.supportsTools,
        supportsVision = modelSpec.supportsVision,
        isLocal = true,
        maxContextTokens = contextTokens,
    )

    override fun stream(request: LlmRequest): Flow<LlmEvent> = channelFlow {
        if (!engine.isLoaded) {
            throw LlmException(LlmFailure.MODEL_NOT_READY)
        }
        val hasImages = request.messages.any { it is LlmMessage.User && it.images.isNotEmpty() }
        if (hasImages && !capabilities.supportsVision) {
            throw LlmException(LlmFailure.INVALID_REQUEST)
        }
        val preferThinkingTemplate = !modelSpec.family.equals("MiniCPM-V", ignoreCase = true)
        val turnConfig = LocalGenerationPolicy.forTurn(
            generationConfig, modelSpec.id,
            request.messages.filterIsInstance<LlmMessage.User>().lastOrNull()?.text.orEmpty(),
            request.tools.isNotEmpty(),
        )
        val started = System.nanoTime()
        var parsed = runSinglePass(request, useThinkingTemplate = preferThinkingTemplate, config = turnConfig)
        if (preferThinkingTemplate && parsed.generatedCount == 0 &&
            parsed.visibleText.isEmpty() && parsed.proposals.isEmpty()
        ) {
            // 部分量化模型在注入空 <think> 块时会直接吐出 EOG，自动退回无 <think> 模板重试一次
            // Retrying the template must not restart the entire timeout budget.
            val remaining = turnConfig.timeoutMs - (System.nanoTime() - started) / 1_000_000L
            if (remaining <= 0L) throw LlmException(LlmFailure.TIMEOUT)
            parsed = runSinglePass(request, useThinkingTemplate = false, config = turnConfig.copy(timeoutMs = remaining))
        }

        if (parsed.generatedCount >= turnConfig.maxTokens) {
            // A capped generation can contain an incomplete sequence of tool actions.
            // Never dispatch any proposals from such a sequence.
            send(LlmEvent.Finished(LlmFinishReason.LENGTH))
        } else if (parsed.proposals.isNotEmpty()) {
            for (proposal in parsed.proposals) {
                send(LlmEvent.ToolProposed(proposal))
            }
            send(LlmEvent.Finished(LlmFinishReason.TOOL_CALLS))
        } else {
            send(LlmEvent.Finished(LlmFinishReason.STOP))
        }
    }

    private data class PassOutcome(
        val generatedCount: Int,
        val visibleText: String,
        val proposals: List<com.aqaraassistant.llm.LlmToolProposal>,
    )

    private suspend fun ProducerScope<LlmEvent>.runSinglePass(
        request: LlmRequest,
        useThinkingTemplate: Boolean,
        config: LocalGenerationConfig,
    ): PassOutcome {
        val toolSyntax = if (modelSpec.family.equals("MiniCPM-V", ignoreCase = true)) {
            LocalToolSyntax.QWEN_XML_TOOL_CALL
        } else {
            LocalToolSyntax.MINICPM5_XML
        }
        val prompt = MiniCpmPromptFormatter.format(
            request = request,
            enableThinking = false,
            useThinkingTemplate = useThinkingTemplate,
            toolSyntax = toolSyntax,
        )
        val filter = MiniCpmStreamFilter()
        val startedAt = (System.nanoTime() / 1_000_000L)
        var firstTokenAt: Long? = null
        var firstVisibleAt: Long? = null
        var emittedVisibleChars = 0

        val result = try {
            withTimeoutOrNull(config.timeoutMs) {
                engine.generate(prompt, config) { piece ->
                    if (firstTokenAt == null && piece.isNotEmpty()) {
                        firstTokenAt = (System.nanoTime() / 1_000_000L)
                    }
                    val visibleDelta = filter.feed(piece)
                    if (!visibleDelta.isNullOrEmpty()) {
                        if (firstVisibleAt == null && visibleDelta.isNotBlank()) firstVisibleAt = System.nanoTime() / 1_000_000L
                        emittedVisibleChars += visibleDelta.length
                        send(LlmEvent.TextDelta(visibleDelta))
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            engine.cancelGeneration()
            throw cancelled
        }

        if (result == null) {
            engine.cancelGeneration()
            onErrorRecorded(if (firstTokenAt == null) "端侧首字超时" else "端侧生成超时")
            throw LlmException(LlmFailure.TIMEOUT)
        }

        result.exceptionOrNull()?.let { err ->
            if (err is LocalContextExceededException) {
                throw LlmException(LlmFailure.CONTEXT_EXCEEDED)
            }
            onErrorRecorded(err.message?.take(120).orEmpty())
            throw LlmException(LlmFailure.LOCAL_INFERENCE_FAILED)
        }

        filter.flushTail()?.let { tail ->
            if (tail.isNotEmpty()) {
                if (firstVisibleAt == null && tail.isNotBlank()) firstVisibleAt = System.nanoTime() / 1_000_000L
                emittedVisibleChars += tail.length
                send(LlmEvent.TextDelta(tail))
            }
        }

        val generatedCount = result.getOrDefault(0)
        val totalMs = ((System.nanoTime() / 1_000_000L) - startedAt).coerceAtLeast(1L)
        val ttftMs = ((firstTokenAt ?: (System.nanoTime() / 1_000_000L)) - startedAt).coerceAtLeast(0L)
        val decodeMs = (totalMs - ttftMs).coerceAtLeast(1L)
        val tps = generatedCount * 1000f / totalMs.toFloat()
        val decodeTps = if (generatedCount > 1) {
            (generatedCount - 1) * 1000f / decodeMs.toFloat()
        } else {
            tps
        }
        onStatsRecorded(
            LocalInferenceStats(
                modelId = modelSpec.id,
                ttftMs = ttftMs,
                firstVisibleMs = firstVisibleAt?.minus(startedAt),
                totalMs = totalMs,
                generatedTokens = generatedCount,
                tokensPerSecond = tps,
                decodeTokensPerSecond = decodeTps,
                backendInfo = engine.activeBackendSummary,
            ),
        )

        val parsed = MiniCpmOutputParser.parse(filter.rawText(), request.tools)
        if (parsed.proposals.isEmpty() && emittedVisibleChars == 0 && parsed.visibleText.isNotEmpty()) {
            send(LlmEvent.TextDelta(parsed.visibleText))
        }
        return PassOutcome(
            generatedCount = generatedCount,
            visibleText = parsed.visibleText,
            proposals = parsed.proposals,
        )
    }
}
