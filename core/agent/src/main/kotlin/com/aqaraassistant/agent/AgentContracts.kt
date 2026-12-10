package com.aqaraassistant.agent

import com.aqaraassistant.llm.LlmToolProposal
import kotlinx.serialization.json.JsonObject

/** 整轮智能体任务的执行状态。 */
enum class AgentExecutionStatus {
    SUCCESS,
    PARTIAL_SUCCESS,
    FAILED,
    OUTCOME_UNKNOWN,
    NEEDS_CONFIRMATION,
    CANCELLED,
}

/** 一次高风险操作等待用户确认的上下文信息。 */
data class PendingConfirmation(
    val confirmationId: String,
    val toolName: String,
    val summary: String,
    val reason: String,
    val arguments: JsonObject,
    val originalPrompt: String,
) {
    override fun toString(): String = "PendingConfirmation(id=$confirmationId, toolName=$toolName)"
}

/** 单次工具执行的显式状态结果（区分已核实成功、已提交未确认、失败、结果未知与需确认）。 */
sealed interface ToolExecutionOutcome {
    data class Success(
        val payload: String,
        val verified: Boolean = true,
    ) : ToolExecutionOutcome

    data class SubmittedUnconfirmed(
        val payload: String,
    ) : ToolExecutionOutcome

    data class Failed(
        val reason: String,
    ) : ToolExecutionOutcome

    data class OutcomeUnknown(
        val reason: String,
    ) : ToolExecutionOutcome

    data class NeedsConfirmation(
        val pending: PendingConfirmation,
    ) : ToolExecutionOutcome
}

/** 单步执行审计轨迹，用于 UI 展示与参赛性能评测。 */
data class AgentStepTrace(
    val round: Int,
    val toolName: String,
    val status: String,
    val durationMs: Long,
    val summary: String,
)

/** 端侧/云端单轮推理指标记录。 */
data class AgentInferenceMetrics(
    val isLocalModel: Boolean,
    val modelName: String,
    val ttftMs: Long? = null,
    val totalMs: Long = 0L,
    val toolCallsCount: Int = 0,
    val selectedToolsCount: Int = 0,
)

/** 智能体单轮任务总返回。 */
data class AgentTurnResult(
    val reply: String,
    val status: AgentExecutionStatus,
    val traces: List<AgentStepTrace>,
    val metrics: AgentInferenceMetrics,
    val pendingConfirmation: PendingConfirmation? = null,
    val credentialVerified: Boolean = false,
)

/**
 * Fixed-field diagnostic record. Never include prompts, replies, model identifiers,
 * tool names, tool arguments or raw tool payloads in persistent diagnostics.
 */
fun AgentTurnResult.performanceDiagnosticLine(): String = buildString {
    append("agent status=").append(status.name)
    append(" local=").append(metrics.isLocalModel)
    append(" totalMs=").append(metrics.totalMs.coerceAtLeast(0L))
    append(" ttftMs=").append(metrics.ttftMs?.coerceAtLeast(0L) ?: -1L)
    append(" calls=").append(metrics.toolCallsCount.coerceAtLeast(0))
    append(" selected=").append(metrics.selectedToolsCount.coerceAtLeast(0))
    append(" toolMs=").append(traces.sumOf { it.durationMs.coerceAtLeast(0L) })
    append(" toolRounds=").append(traces.maxOfOrNull { it.round } ?: 0)
}

/** 智能体运行约束配置。 */
data class AgentConfig(
    val maxRounds: Int = 6,
    val maxToolCalls: Int = 8,
    val singleToolTimeoutMs: Long = 15_000L,
    val overallTimeoutMs: Long = 120_000L,
    val isLocalModel: Boolean = false,
    val maxLocalTools: Int = 8,
) {
    init {
        require(maxRounds in 1..12)
        require(maxToolCalls in 1..24)
        require(singleToolTimeoutMs > 0 && overallTimeoutMs > 0)
    }
}

/** 宿主工具执行桥接接口。 */
fun interface AgentToolExecutor {
    suspend fun execute(
        proposal: LlmToolProposal,
        approvedConfirmationId: String?,
    ): ToolExecutionOutcome
}
