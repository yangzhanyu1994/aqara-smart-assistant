package com.aqaraassistant.agent

/** Intentionally narrow: compound commands, writes, and ambiguous requests stay in the normal agent. */
object HomeStatusIntent {
    private val exact = setOf(
        "查看全屋设备状态", "查询全屋设备状态", "看看全屋设备状态", "看一下全屋设备状态",
        "查看所有设备状态", "查询所有设备状态", "看看所有设备状态",
        "查看全部设备状态", "查询全部设备状态",
        "查看家中设备状态", "查看家里所有设备状态", "查询家里所有设备状态",
        "全屋设备状态", "所有设备状态", "全屋设备状态如何", "全屋设备状态怎么样",
    )

    private val lightsOn = Regex("(?:家里|家中|全屋)?(?:现在|目前)?(?:还有)?哪些灯(?:还|是)?(?:开着|亮着|没关)(?:的|呢)?")

    fun asksLightsOn(prompt: String) = lightsOn.matches(normalize(prompt).removePrefix("问"))

    private fun normalize(prompt: String) = prompt.trim().replace(Regex("\\s+"), "")
            .trimEnd('。', '？', '?', '！', '!', '，', ',')
            .removePrefix("请帮我").removePrefix("帮我").removePrefix("请")

    fun matches(prompt: String) = normalize(prompt) in exact

    data class Light(val name: String, val on: Boolean?)

    fun summarizeLights(lights: List<Light>, timedOut: Boolean): String {
        if (lights.isEmpty()) return "没有已同步的可见灯具，请先同步设备。"
        val on = lights.filter { it.on == true }
        val unknown = lights.count { it.on == null }
        return buildString {
            when {
                on.isNotEmpty() -> append("还开着的灯有：").append(on.joinToString("、") { it.name }).append("。")
                unknown == 0 -> append("已查询的 ${lights.size} 盏灯都已关闭。")
                unknown == lights.size -> append("未能确认灯具开关状态。")
                else -> append("已确认的 ${lights.size - unknown} 盏灯都已关闭。")
            }
            if (unknown > 0) append("${unknown} 盏灯状态未知。")
            if (timedOut) append("查询超时。")
        }
    }

    data class Reading(val room: String, val name: String, val status: String?)

    /** Only statuses read during this request count as verified; missing entries remain unknown. */
    fun summarize(readings: List<Reading>, timedOut: Boolean): String {
        if (readings.isEmpty()) return "当前没有已同步的可见设备，请先连接家庭并同步设备。"
        val known = readings.count { !it.status.isNullOrBlank() }
        val header = if (known == 0) "【结果未知】未取得实时设备状态"
            else "全屋设备状态：已读取 $known/${readings.size} 台"
        return buildString {
            append(header)
            if (known < readings.size) append("，${readings.size - known} 台状态未知")
            if (timedOut) append("（查询达到时间上限）")
            append("。")
            readings.groupBy { it.room.ifBlank { "未分房" } }.forEach { (room, devices) ->
                append("\n").append(room).append("：")
                append(devices.joinToString("；") { "${it.name}：${it.status?.takeIf(String::isNotBlank) ?: "状态未知"}" })
            }
        }
    }
}
