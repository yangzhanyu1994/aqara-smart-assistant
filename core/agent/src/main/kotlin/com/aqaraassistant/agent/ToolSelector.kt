package com.aqaraassistant.agent

import com.aqaraassistant.llm.LlmToolDefinition

/**
 * 确定性工具筛选器：
 * 针对轻量端侧模型（如 MiniCPM5-1B/2B），根据用户意图筛选最相关的 6~8 个工具，
 * 避免注入全量 30+ MCP 工具和冗长 Schema 撑爆端侧上下文并降低准确率。
 */
object ToolSelector {

    private val coreControlTools = listOf(
        "list_home_devices",
        "control_light",
        "run_scene",
        "aqara__device_status_inquiry",
        "aqara__device_status_control",
        "aqara__scene_run",
    )

    private val queryOrCheckKeywords = listOf(
        "睡", "检查", "状态", "开着", "没关", "多少", "哪些", "全部", "家里", "看", "查", "传感器",
        "温度", "湿度", "门窗", "人体", "关掉", "关闭所有", "全部关", "电影", "影院", "观影", "窗帘",
    )
    private val sceneKeywords = listOf(
        "场景", "模式", "会客", "观影", "电影", "回家", "离家", "睡眠", "创建场景", "设置",
    )
    private val automationKeywords = listOf(
        "定时", "每天", "点叫我", "闹钟", "分钟后", "自动化", "蓝牙", "围栏", "wifi", "触发",
    )
    private val calendarTimeKeywords = listOf(
        "时间", "几点", "日期", "星期", "日程", "日历", "会议", "提醒", "安排", "今天", "明天",
    )
    private val locationKeywords = listOf(
        "位置", "哪里", "城市", "天气", "定位", "区",
    )
    private val memoryKeywords = listOf(
        "记住", "偏好", "习惯", "喜欢", "记忆",
    )
    private val logKeywords = listOf(
        "日志", "记录", "刚才", "操作历史",
    )

    fun selectToolsForPrompt(
        prompt: String,
        allTools: List<LlmToolDefinition>,
        isLocalModel: Boolean,
        maxLocalTools: Int = 8,
        maxCloudTools: Int = 32,
    ): List<LlmToolDefinition> {
        if (allTools.isEmpty()) return emptyList()
        if (!isLocalModel) {
            return allTools.take(maxCloudTools)
        }
        val lower = prompt.lowercase()
        val byName = allTools.associateBy { it.name }
        val picked = linkedMapOf<String, LlmToolDefinition>()

        fun addIfPresent(name: String) {
            if (picked.size >= maxLocalTools) return
            byName[name]?.let { picked[name] = it }
        }

        if (queryOrCheckKeywords.any { lower.contains(it) }) {
            addIfPresent("list_home_devices")
            addIfPresent("aqara__device_status_inquiry")
            addIfPresent("control_light")
            addIfPresent("aqara__device_status_control")
            addIfPresent("aqara__fuzzy_device_batch_control")
        }

        if (sceneKeywords.any { lower.contains(it) }) {
            addIfPresent("run_scene")
            addIfPresent("aqara__scene_base_inquiry")
            addIfPresent("aqara__scene_run")
            addIfPresent("create_ai_scene")
        }

        if (automationKeywords.any { lower.contains(it) }) {
            addIfPresent("create_automation")
            addIfPresent("propose_local_automation")
            addIfPresent("aqara__automation_base_inquiry")
            addIfPresent("aqara__automation_enable_disable")
        }

        if (calendarTimeKeywords.any { lower.contains(it) }) {
            addIfPresent("get_current_time")
            addIfPresent("read_calendar_events")
            addIfPresent("list_calendars")
        }

        if (locationKeywords.any { lower.contains(it) }) {
            addIfPresent("get_current_location")
        }

        if (memoryKeywords.any { lower.contains(it) }) {
            addIfPresent("save_memory_fact")
            addIfPresent("query_memory_graph")
        }

        if (logKeywords.any { lower.contains(it) }) {
            addIfPresent("read_local_operation_log")
            addIfPresent("aqara__device_log_inquiry")
        }

        for (core in coreControlTools) {
            addIfPresent(core)
        }

        if (picked.size < maxLocalTools && (lower.contains("搜索") || lower.contains("查一下") || lower.contains("联网"))) {
            for (tool in allTools) {
                if (picked.size >= maxLocalTools) break
                if (!tool.name.startsWith("aqara__")) {
                    picked.putIfAbsent(tool.name, tool)
                }
            }
        }

        if (picked.isEmpty()) {
            return allTools.take(maxLocalTools)
        }
        return picked.values.toList()
    }
}
