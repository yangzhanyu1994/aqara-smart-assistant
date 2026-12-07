package skills

import host.ToolId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SkillAgentBridgeTest {
    private val validFingerprint = "a".repeat(64)

    @Test
    fun `describeInstalledSkills marks high risk tools and filters tools distinctly`() {
        val bedtimeSkill = InstalledSkill(
            id = "bedtime-routine",
            version = "1.0.0",
            fingerprint = validFingerprint,
            enabled = true,
            steps = listOf(
                SkillStep(ToolId("aqara", "turn_off_light"), """{"room":"bedroom"}"""),
                SkillStep(ToolId("aqara", "turn_off_light"), """{"room":"living"}"""),
            ),
        )
        val lockSkill = InstalledSkill(
            id = "away-lock",
            version = "1.2.0",
            fingerprint = validFingerprint,
            enabled = false,
            steps = listOf(
                SkillStep(ToolId("aqara", "switch_home"), """{"home_id":"h1"}"""),
            ),
        )

        val summaries = SkillAgentBridge.describeInstalledSkills(
            skills = listOf(bedtimeSkill, lockSkill),
            descriptions = mapOf("bedtime-routine" to "睡前关闭全屋灯光"),
            keywordMap = mapOf("bedtime-routine" to setOf("睡觉", "晚安")),
        )

        assertEquals(2, summaries.size)
        assertEquals("睡前关闭全屋灯光", summaries[0].description)
        assertEquals(1, summaries[0].toolIds.size)
        assertFalse(summaries[0].requiresConfirmation)
        assertTrue(summaries[1].requiresConfirmation)
        assertFalse(summaries[1].enabled)
    }

    @Test
    fun `selectRelevantSkills ignores disabled skills and ranks matches`() {
        val candidates = listOf(
            SkillCapabilitySummary(
                skillId = "bedtime-mode",
                version = "1.0.0",
                description = "夜间睡前关灯并进入睡眠场景",
                keywords = setOf("睡前", "晚安"),
                enabled = true,
            ),
            SkillCapabilitySummary(
                skillId = "morning-curtain",
                version = "1.0.0",
                description = "早晨拉开窗帘",
                keywords = setOf("起床", "窗帘"),
                enabled = true,
            ),
            SkillCapabilitySummary(
                skillId = "disabled-night",
                version = "1.0.0",
                description = "已禁用的晚安技能",
                keywords = setOf("晚安"),
                enabled = false,
            ),
        )

        val selected = SkillAgentBridge.selectRelevantSkills(
            prompt = "准备睡觉了，帮我执行晚安模式",
            candidates = candidates,
            maxResults = 2,
        )

        assertEquals(1, selected.size)
        assertEquals("bedtime-mode", selected.single().skillId)
    }

    @Test
    fun `formatAuditTrail renders human readable audit steps`() {
        val text = SkillAgentBridge.formatAuditTrail(
            listOf(
                SkillAudit("bedtime-mode", "1.0.0", 0, ToolId("aqara", "control_device"), AuditStatus.SUCCEEDED),
                SkillAudit("bedtime-mode", "1.0.0", 1, ToolId("aqara", "query_status"), AuditStatus.CANCELLED_UNKNOWN),
            ),
        )

        assertTrue(text.contains("bedtime-mode@1.0.0"))
        assertTrue(text.contains("步骤#1 aqara.control_device -> 成功"))
        assertTrue(text.contains("步骤#2 aqara.query_status -> 已中止(结果未知)"))
    }
}
