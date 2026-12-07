package skills

import host.ToolId

/**
 * 供 Agent 决策阶段展示与筛选的技能能力摘要（不包含未授权的脚本或参数）。
 */
data class SkillCapabilitySummary(
    val skillId: String,
    val version: String,
    val description: String,
    val keywords: Set<String> = emptySet(),
    val toolIds: List<ToolId> = emptyList(),
    val enabled: Boolean = true,
    val requiresConfirmation: Boolean = false,
)

/**
 * Skills 与智能体工具选择的协同桥接。
 * 保持 SkillRuntime 固定步骤、指纹与权限校验机制不变，仅提供摘要生成、相关性筛选与审计展示。
 */
object SkillAgentBridge {
    private val defaultHighRiskToolNames = setOf(
        "switch_home",
        "device_firmware_upgrade",
        "unlock_door",
        "disarm_security",
    )

    /**
     * 将已安装技能转换为能力摘要，过滤禁用或空步骤之外的冗余明细。
     */
    fun describeInstalledSkills(
        skills: List<InstalledSkill>,
        descriptions: Map<String, String> = emptyMap(),
        keywordMap: Map<String, Set<String>> = emptyMap(),
        highRiskToolNames: Set<String> = defaultHighRiskToolNames,
    ): List<SkillCapabilitySummary> = skills.map { skill ->
        val tools = skill.steps.map { it.tool }.distinct()
        val needsConfirm = tools.any { it.name in highRiskToolNames }
        SkillCapabilitySummary(
            skillId = skill.id,
            version = skill.version,
            description = descriptions[skill.id]?.takeIf { it.isNotBlank() } ?: skill.id,
            keywords = keywordMap[skill.id].orEmpty(),
            toolIds = tools,
            enabled = skill.enabled,
            requiresConfirmation = needsConfirm,
        )
    }

    /**
     * 根据用户指令动态筛选已启用的相关技能，避免注入无关技能增加端侧模型上下文压力。
     */
    fun selectRelevantSkills(
        prompt: String,
        candidates: List<SkillCapabilitySummary>,
        maxResults: Int = 3,
    ): List<SkillCapabilitySummary> {
        if (maxResults <= 0 || prompt.isBlank()) return emptyList()
        val normalizedPrompt = prompt.trim().lowercase()
        val tokens = normalizedPrompt
            .split(Regex("[\\s,，。！？、;；:：()（）]+"))
            .filter { it.length >= 2 }
            .toSet()

        return candidates
            .asSequence()
            .filter { it.enabled }
            .map { skill -> skill to scoreSkill(normalizedPrompt, tokens, skill) }
            .filter { (_, score) -> score > 0 }
            .sortedByDescending { (_, score) -> score }
            .take(maxResults)
            .map { (skill, _) -> skill }
            .toList()
    }

    /**
     * 将技能执行审计轨迹格式化为可展示的简洁记录。
     */
    fun formatAuditTrail(audits: List<SkillAudit>): String {
        if (audits.isEmpty()) return "暂无技能执行记录"
        return audits.joinToString("\n") { audit ->
            val stepLabel = audit.stepIndex?.let { "步骤#${it + 1}" } ?: "准入检查"
            val toolLabel = audit.tool?.let { "${it.serverId}.${it.name}" } ?: "-"
            val statusLabel = when (audit.status) {
                AuditStatus.DENIED -> "已拒绝"
                AuditStatus.DISPATCHING -> "执行中"
                AuditStatus.SUCCEEDED -> "成功"
                AuditStatus.TOOL_FAILED -> "工具失败"
                AuditStatus.CANCELLED_UNKNOWN -> "已中止(结果未知)"
            }
            "[${audit.skillId}@${audit.version}] $stepLabel $toolLabel -> $statusLabel"
        }
    }

    private fun scoreSkill(
        normalizedPrompt: String,
        tokens: Set<String>,
        skill: SkillCapabilitySummary,
    ): Int {
        var score = 0
        val idLower = skill.skillId.lowercase()
        val descLower = skill.description.lowercase()
        if (normalizedPrompt.contains(idLower)) score += 6
        for (keyword in skill.keywords) {
            val kw = keyword.trim().lowercase()
            if (kw.isNotEmpty() && normalizedPrompt.contains(kw)) {
                score += 5
            }
        }
        for (token in tokens) {
            if (idLower.contains(token)) score += 3
            if (descLower.contains(token)) score += 2
            if (skill.toolIds.any { it.name.lowercase().contains(token) }) score += 2
        }
        return score
    }
}
