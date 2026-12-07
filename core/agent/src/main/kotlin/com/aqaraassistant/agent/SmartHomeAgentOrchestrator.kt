package com.aqaraassistant.agent

import com.aqaraassistant.llm.LlmEvent
import com.aqaraassistant.llm.LlmFinishReason
import com.aqaraassistant.llm.LlmGateway
import com.aqaraassistant.llm.LlmMessage
import com.aqaraassistant.llm.LlmRequest
import com.aqaraassistant.llm.LlmToolDefinition
import com.aqaraassistant.llm.LlmToolProposal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 智能体多步任务编排引擎：
 * - 支持最大轮次与最大工具调用次数约束；
 * - 防重复执行相同写操作及对未知结果写操作无条件重试；
 * - 拦截未授权/未在本次工具列表中的幻觉工具名；
 * - 区分成功、部分成功、失败、结果未知与高风险待确认；
 * - 当写操作失败或未确认时，强制防止模型回复虚报成功。
 */
class SmartHomeAgentOrchestrator(
    private val gateway: LlmGateway,
    private val executor: AgentToolExecutor,
    private val config: AgentConfig = AgentConfig(),
    private val writeToolPredicate: (String) -> Boolean = { defaultIsWriteTool(it) },
) {
    suspend fun run(
        modelName: String,
        messages: List<LlmMessage>,
        selectedTools: List<LlmToolDefinition>,
        approvedConfirmationId: String? = null,
        onTextDelta: suspend (round: Int, fullText: String) -> Unit = { _, _ -> },
        onRoundStarting: suspend (round: Int, bubbleText: String) -> Unit = { _, _ -> },
        onToolExecuting: suspend (toolName: String) -> Unit = {},
    ): AgentTurnResult {
        val startedAt = System.currentTimeMillis()
        var firstTokenAt: Long? = null
        val history = messages.toMutableList()
        val allowedToolNames = selectedTools.map { it.name }.toSet()
        val traces = mutableListOf<AgentStepTrace>()
        val executedWriteSignatures = mutableSetOf<String>()
        val unknownOutcomeWriteSignatures = mutableSetOf<String>()

        var totalToolCalls = 0
        var anyWriteFailed = false
        var anyWriteUnconfirmed = false
        var anyWriteUnknown = false
        var anyWriteVerified = false
        var credentialVerified = false
        var lastReply = ""

        val timedResult = withTimeoutOrNull(config.overallTimeoutMs) {
            for (round in 1..config.maxRounds) {
                currentCoroutineContext().ensureActive()
                onRoundStarting(round, "")

                val buffer = StringBuilder()
                val proposals = mutableListOf<LlmToolProposal>()
                var finish: LlmFinishReason? = null

                gateway.stream(
                    LlmRequest(
                        model = modelName,
                        messages = history,
                        tools = selectedTools,
                    ),
                ).collect { event ->
                    when (event) {
                        is LlmEvent.TextDelta -> {
                            if (firstTokenAt == null && event.text.isNotEmpty()) {
                                firstTokenAt = System.currentTimeMillis()
                            }
                            val remaining = 4_000 - buffer.length
                            if (remaining > 0) buffer.append(event.text.take(remaining))
                            onTextDelta(round, buffer.toString())
                        }
                        is LlmEvent.ToolProposed -> proposals += event.proposal
                        is LlmEvent.Finished -> finish = event.reason
                    }
                }
                currentCoroutineContext().ensureActive()

                if ((finish == LlmFinishReason.TOOL_CALLS || proposals.isNotEmpty()) && proposals.isNotEmpty()) {
                    history += LlmMessage.Assistant(buffer.toString().ifBlank { null }, proposals)
                    for (proposal in proposals) {
                        if (totalToolCalls >= config.maxToolCalls) {
                            traces += AgentStepTrace(
                                round = round,
                                toolName = proposal.name,
                                status = "LIMIT_REACHED",
                                durationMs = 0L,
                                summary = "已达到单轮最大工具调用次数上限 (${config.maxToolCalls})",
                            )
                            return@withTimeoutOrNull AgentTurnResult(
                                reply = buildHonestGuardSummary(
                                    baseReply = "任务步骤较多，已达到单次安全执行上限（${config.maxToolCalls} 步），请拆分成小步骤继续。",
                                    anyWriteFailed = anyWriteFailed,
                                    anyWriteUnconfirmed = anyWriteUnconfirmed,
                                    anyWriteUnknown = anyWriteUnknown,
                                ),
                                status = AgentExecutionStatus.PARTIAL_SUCCESS,
                                traces = traces.toList(),
                                metrics = buildMetrics(modelName, startedAt, firstTokenAt, totalToolCalls, selectedTools.size),
                                credentialVerified = credentialVerified,
                            )
                        }

                        if (proposal.name !in allowedToolNames) {
                            val rejectedMsg = "【已拦截】工具「${proposal.name}」未在本次授权工具列表内。"
                            traces += AgentStepTrace(round, proposal.name, "DENIED", 0L, rejectedMsg)
                            history += LlmMessage.ToolResult(proposal.callId, rejectedMsg)
                            continue
                        }

                        val signature = "${proposal.name}::${proposal.arguments}"
                        val isWrite = writeToolPredicate(proposal.name)
                        if (isWrite && signature in unknownOutcomeWriteSignatures) {
                            val blockedMsg = "【已阻止重复执行】写操作「${proposal.name}」上次结果未知，禁止无条件重试，请先查询设备状态。"
                            traces += AgentStepTrace(round, proposal.name, "BLOCKED_RETRY", 0L, blockedMsg)
                            history += LlmMessage.ToolResult(proposal.callId, blockedMsg)
                            anyWriteUnknown = true
                            continue
                        }
                        if (isWrite && signature in executedWriteSignatures) {
                            val dupMsg = "【已跳过重复操作】本轮已执行过完全相同的「${proposal.name}」调用。"
                            traces += AgentStepTrace(round, proposal.name, "SKIPPED_DUPLICATE", 0L, dupMsg)
                            history += LlmMessage.ToolResult(proposal.callId, dupMsg)
                            continue
                        }

                        totalToolCalls++
                        onToolExecuting(proposal.name)
                        val toolStart = System.currentTimeMillis()
                        val outcome = try {
                            withTimeoutOrNull(config.singleToolTimeoutMs) {
                                executor.execute(proposal, approvedConfirmationId)
                            } ?: ToolExecutionOutcome.OutcomeUnknown("工具「${proposal.name}」执行超时，结果未知，请查询状态确认。")
                        } catch (c: CancellationException) {
                            throw c
                        } catch (_: Exception) {
                            ToolExecutionOutcome.Failed("工具「${proposal.name}」执行遇到参数或内部异常。")
                        }
                        val toolElapsed = System.currentTimeMillis() - toolStart

                        when (outcome) {
                            is ToolExecutionOutcome.NeedsConfirmation -> {
                                traces += AgentStepTrace(round, proposal.name, "NEEDS_CONFIRMATION", toolElapsed, outcome.pending.reason)
                                return@withTimeoutOrNull AgentTurnResult(
                                    reply = "检测到高风险操作「${outcome.pending.summary}」，需要您确认后才能继续执行。",
                                    status = AgentExecutionStatus.NEEDS_CONFIRMATION,
                                    traces = traces.toList(),
                                    metrics = buildMetrics(modelName, startedAt, firstTokenAt, totalToolCalls, selectedTools.size),
                                    pendingConfirmation = outcome.pending,
                                    credentialVerified = credentialVerified,
                                )
                            }
                            is ToolExecutionOutcome.Success -> {
                                if (isWrite) {
                                    executedWriteSignatures += signature
                                    if (outcome.verified) anyWriteVerified = true else anyWriteUnconfirmed = true
                                }
                                traces += AgentStepTrace(round, proposal.name, if (outcome.verified) "SUCCESS" else "SUBMITTED", toolElapsed, outcome.payload.take(120))
                                history += LlmMessage.ToolResult(proposal.callId, outcome.payload)
                            }
                            is ToolExecutionOutcome.SubmittedUnconfirmed -> {
                                if (isWrite) {
                                    executedWriteSignatures += signature
                                    anyWriteUnconfirmed = true
                                }
                                traces += AgentStepTrace(round, proposal.name, "SUBMITTED_UNCONFIRMED", toolElapsed, outcome.payload.take(120))
                                history += LlmMessage.ToolResult(proposal.callId, outcome.payload)
                            }
                            is ToolExecutionOutcome.Failed -> {
                                if (isWrite) anyWriteFailed = true
                                traces += AgentStepTrace(round, proposal.name, "FAILED", toolElapsed, outcome.reason.take(120))
                                history += LlmMessage.ToolResult(proposal.callId, "【执行失败】${outcome.reason}")
                            }
                            is ToolExecutionOutcome.OutcomeUnknown -> {
                                if (isWrite) {
                                    unknownOutcomeWriteSignatures += signature
                                    anyWriteUnknown = true
                                }
                                traces += AgentStepTrace(round, proposal.name, "OUTCOME_UNKNOWN", toolElapsed, outcome.reason.take(120))
                                history += LlmMessage.ToolResult(proposal.callId, "【结果未知】${outcome.reason}")
                            }
                        }
                    }
                    continue
                }

                lastReply = buffer.toString().trim()
                if (finish == LlmFinishReason.STOP && lastReply.isNotBlank()) {
                    credentialVerified = true
                    val finalReply = buildHonestGuardSummary(
                        baseReply = lastReply,
                        anyWriteFailed = anyWriteFailed,
                        anyWriteUnconfirmed = anyWriteUnconfirmed,
                        anyWriteUnknown = anyWriteUnknown,
                    )
                    val overallStatus = resolveOverallStatus(anyWriteFailed, anyWriteUnconfirmed, anyWriteUnknown, anyWriteVerified)
                    return@withTimeoutOrNull AgentTurnResult(
                        reply = finalReply,
                        status = overallStatus,
                        traces = traces.toList(),
                        metrics = buildMetrics(modelName, startedAt, firstTokenAt, totalToolCalls, selectedTools.size),
                        credentialVerified = true,
                    )
                }

                val fallback = if (finish == LlmFinishReason.FILTERED) {
                    "模型未返回可显示的回复。"
                } else {
                    lastReply.ifBlank { "模型回复未完整结束，请重试。" }
                }
                return@withTimeoutOrNull AgentTurnResult(
                    reply = buildHonestGuardSummary(fallback, anyWriteFailed, anyWriteUnconfirmed, anyWriteUnknown),
                    status = if (anyWriteFailed || lastReply.isBlank()) AgentExecutionStatus.FAILED else AgentExecutionStatus.PARTIAL_SUCCESS,
                    traces = traces.toList(),
                    metrics = buildMetrics(modelName, startedAt, firstTokenAt, totalToolCalls, selectedTools.size),
                    credentialVerified = credentialVerified,
                )
            }

            AgentTurnResult(
                reply = buildHonestGuardSummary(
                    baseReply = lastReply.ifBlank { "已达到最大对话轮次（${config.maxRounds} 轮），请查收当前执行结果。" },
                    anyWriteFailed = anyWriteFailed,
                    anyWriteUnconfirmed = anyWriteUnconfirmed,
                    anyWriteUnknown = anyWriteUnknown,
                ),
                status = AgentExecutionStatus.PARTIAL_SUCCESS,
                traces = traces.toList(),
                metrics = buildMetrics(modelName, startedAt, firstTokenAt, totalToolCalls, selectedTools.size),
                credentialVerified = credentialVerified,
            )
        }

        if (timedResult != null) return timedResult
        return AgentTurnResult(
            reply = "任务执行整体超时（超过 ${config.overallTimeoutMs / 1000} 秒），部分操作可能尚未确认，请核查设备状态。",
            status = AgentExecutionStatus.OUTCOME_UNKNOWN,
            traces = traces.toList(),
            metrics = buildMetrics(modelName, startedAt, firstTokenAt, totalToolCalls, selectedTools.size),
            credentialVerified = credentialVerified,
        )
    }

    private fun resolveOverallStatus(
        anyWriteFailed: Boolean,
        anyWriteUnconfirmed: Boolean,
        anyWriteUnknown: Boolean,
        anyWriteVerified: Boolean,
    ): AgentExecutionStatus = when {
        anyWriteUnknown -> AgentExecutionStatus.OUTCOME_UNKNOWN
        anyWriteFailed && anyWriteVerified -> AgentExecutionStatus.PARTIAL_SUCCESS
        anyWriteFailed -> AgentExecutionStatus.FAILED
        anyWriteUnconfirmed && !anyWriteVerified -> AgentExecutionStatus.PARTIAL_SUCCESS
        else -> AgentExecutionStatus.SUCCESS
    }

    /** 防止模型在写操作失败/未确认/未知时用“已完成/已关闭”等措辞虚报成功。 */
    private fun buildHonestGuardSummary(
        baseReply: String,
        anyWriteFailed: Boolean,
        anyWriteUnconfirmed: Boolean,
        anyWriteUnknown: Boolean,
    ): String {
        if (!anyWriteFailed && !anyWriteUnconfirmed && !anyWriteUnknown) return baseReply
        val warnings = buildList {
            if (anyWriteFailed) add("部分设备控制未成功或状态回读不一致")
            if (anyWriteUnknown) add("存在执行结果未知的操作，请核实设备实际状态")
            if (anyWriteUnconfirmed) add("部分指令已提交但设备暂不支持状态回读确认")
        }.joinToString("；")
        val alreadyMentionsCaution = listOf("失败", "未成功", "未确认", "未知", "不一致", "离线", "无法确认")
            .any { baseReply.contains(it) }
        return if (alreadyMentionsCaution) {
            baseReply
        } else {
            "$baseReply\n\n（状态核查提示：$warnings，请勿将未确认的操作视为已生效。）"
        }
    }

    private fun buildMetrics(
        modelName: String,
        startedAt: Long,
        firstTokenAt: Long?,
        toolCalls: Int,
        selectedTools: Int,
    ): AgentInferenceMetrics = AgentInferenceMetrics(
        isLocalModel = config.isLocalModel,
        modelName = modelName,
        ttftMs = firstTokenAt?.let { (it - startedAt).coerceAtLeast(0L) },
        totalMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L),
        toolCallsCount = toolCalls,
        selectedToolsCount = selectedTools,
    )

    companion object {
        private fun defaultIsWriteTool(name: String): Boolean =
            name in setOf("control_light", "run_scene", "create_ai_scene", "create_automation") ||
                name.startsWith("aqara__") && (
                    name.contains("control") || name.contains("run") ||
                        name.contains("enable_disable") || name.contains("upgrade") || name.contains("switch_home")
                    )
    }
}
