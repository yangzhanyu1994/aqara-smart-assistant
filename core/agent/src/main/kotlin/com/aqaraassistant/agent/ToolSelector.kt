package com.aqaraassistant.agent

import com.aqaraassistant.llm.LlmToolDefinition

/**
 * 确定性工具筛选器：
 * 针对 MiniCPM5-2B / MiniCPM-V-4.7-1B，按用户意图筛选有限数量的相关工具，
 * 避免注入全量 30+ MCP 工具和冗长 Schema 撑爆端侧上下文并降低准确率。
 */
object ToolSelector {
    const val LOCAL_LIMIT = 4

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
        "打开", "开启", "关闭", "开灯", "关灯", "亮一点", "暗一点", "暖一点", "冷一点",
        "灯", "亮度", "色温", "空调", "风扇", "插座", "开关", "门锁", "安防", "设备",
        "客厅", "卧室", "主卧", "次卧", "书房", "餐厅", "阳台", "玄关", "厨房", "走廊", "卫生间", "全屋",
    )
    private val sceneKeywords = listOf(
        "场景", "模式", "会客", "观影", "电影", "回家", "离家", "睡眠", "创建场景", "设置",
    )
    private val automationKeywords = listOf(
        "定时", "每天", "点叫我", "闹钟", "分钟后", "自动化", "蓝牙", "围栏", "wifi", "触发",
    )
    private val calendarTimeKeywords = listOf(
        "时间", "几点", "日期", "星期", "几号", "周几", "日程", "日历", "会议", "提醒", "安排",
        "今天有什么", "今天日程", "今天安排", "明天有什么", "明天日程", "明天安排",
    )
    private val locationKeywords = listOf(
        "位置", "哪里", "城市", "天气", "定位", "区域", "所在区", "市区",
    )
    private val memoryKeywords = listOf(
        "记住", "偏好", "习惯", "喜欢", "记忆",
    )
    private val logKeywords = listOf(
        "日志", "记录", "刚才", "操作历史",
    )

    private val hostOnly = Regex("^(请)?(帮我)?(记住[^，。！？?]{1,72}|现在几点了?|今天星期几|今天几号|今天几月几号)[。？?]?$")
    fun isHostOnlyRequest(prompt: String): Boolean = hostOnly.matches(prompt.trim())

    private val toolHints = queryOrCheckKeywords + sceneKeywords + automationKeywords + calendarTimeKeywords +
        locationKeywords + memoryKeywords + logKeywords + listOf("延迟", "联网", "搜索", "加湿器", "净化器",
            "调到", "调至", "拉开", "拉上", "关上", "解锁", "锁上", "执行", "调用", "运行", "再暗", "再亮")

    fun mayNeedTools(prompt: String): Boolean {
        val lower = prompt.lowercase()
        return isHostOnlyRequest(prompt) || toolHints.any { it in lower }
    }

    fun selectToolsForPrompt(
        prompt: String,
        allTools: List<LlmToolDefinition>,
        isLocalModel: Boolean,
        maxLocalTools: Int = LOCAL_LIMIT,
        maxCloudTools: Int = 32,
    ): List<LlmToolDefinition> {
        if (allTools.isEmpty()) return emptyList()
        val lower = prompt.trim().lowercase()
        if (isHostOnlyRequest(prompt)) {
            val names = if ("记住" in lower) listOf("save_memory_fact", "query_memory_graph")
                else listOf("get_current_time")
            return names.mapNotNull { name -> allTools.firstOrNull { it.name == name } }
                .take(if (isLocalModel) maxLocalTools else maxCloudTools)
        }
        // Reserve slots before device words in the embedded action consume them.
        val schedule = automationKeywords.any { lower.contains(it) } || "延迟" in lower
        val remember = memoryKeywords.any { lower.contains(it) }
        val createScene = "创建场景" in lower || "创建模式" in lower
        val priority = buildList {
            if (remember) addAll(listOf("save_memory_fact", "query_memory_graph"))
            if (schedule) addAll(listOf("create_automation", "propose_local_automation",
                "aqara__automation_base_inquiry", "aqara__automation_enable_disable"))
            if (createScene) add("create_ai_scene")
        }
        if (!isLocalModel) {
            if (priority.isEmpty()) return allTools.take(maxCloudTools)
            return allTools.sortedByDescending { it.name in priority }.take(maxCloudTools)
        }
        val byName = allTools.associateBy { it.name }
        val picked = linkedMapOf<String, LlmToolDefinition>()

        fun addIfPresent(name: String) {
            if (picked.size >= maxLocalTools) return
            byName[name]?.let { picked[name] = it }
        }

        priority.forEach { addIfPresent(it) }
        if (remember || schedule || createScene) {
            addIfPresent("list_home_devices")
            addIfPresent("get_current_time")
            // Never substitute a live switch operation for a deferred request.
            return picked.values.toList()
        }

        // A small tool budget must not hide the correct non-light device tool.
        // Only prioritize existing tools; all authorization and readback stay in the host.
        val nonLightTarget = listOf("空调", "窗帘", "风扇", "插座", "门锁", "安防", "加湿器", "净化器")
            .any { lower.contains(it) }
        val explicitDeviceAction = listOf("打开", "开启", "关闭", "关掉", "关上", "调到", "调至", "设置", "拉开", "拉上", "解锁", "锁上")
            .any { lower.contains(it) }
        if (nonLightTarget && explicitDeviceAction) {
            addIfPresent("aqara__device_status_control")
            addIfPresent("aqara__device_status_inquiry")
            addIfPresent("list_home_devices")
        }

        if (queryOrCheckKeywords.any { lower.contains(it) }) {
            if (BulkLightIntent.looksLikeBulkUtterance(prompt)) {
                addIfPresent(BulkLightIntent.TOOL_NAME)
            }
            addIfPresent("list_home_devices")
            addIfPresent("control_light")
            addIfPresent("aqara__device_status_inquiry")
            addIfPresent("run_scene")
            if ("control_light" !in picked) {
                addIfPresent("aqara__device_status_control")
                addIfPresent("aqara__fuzzy_device_batch_control")
            }
        }

        if (sceneKeywords.any { lower.contains(it) }) {
            addIfPresent("run_scene")
            addIfPresent("aqara__scene_base_inquiry")
            addIfPresent("aqara__scene_run")
            addIfPresent("create_ai_scene")
        }


        if (calendarTimeKeywords.any { lower.contains(it) }) {
            addIfPresent("get_current_time")
            addIfPresent("read_calendar_events")
            addIfPresent("list_calendars")
        }

        if (locationKeywords.any { lower.contains(it) }) {
            addIfPresent("get_current_location")
        }


        if (logKeywords.any { lower.contains(it) }) {
            addIfPresent("read_local_operation_log")
            addIfPresent("aqara__device_log_inquiry")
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
            // 纯闲聊/问候等无任何家居与功能意图的指令，不向端侧模型注入冗长工具 Schema
            return emptyList()
        }

        for (core in coreControlTools) {
            if (core == "aqara__device_status_control" && "control_light" in picked) continue
            addIfPresent(core)
        }
        return picked.values.toList()
    }
}
