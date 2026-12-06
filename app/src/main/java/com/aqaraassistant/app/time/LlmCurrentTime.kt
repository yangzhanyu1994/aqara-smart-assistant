package com.aqaraassistant.app.time

import com.aqaraassistant.llm.LlmToolDefinition
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

data class LlmCurrentTimeSnapshot(
    val epochMillis: Long,
    val timeZoneId: String,
    val dateTime24: String,
    val weekdayZh: String,
    val dayKindZh: String,
    val promptLine: String,
    val toolJsonLine: String,
)

object LlmCurrentTime {
    const val TOOL_NAME: String = "get_current_time"

    private val formatter24: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    private val weekdayZh = listOf(
        "星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日",
    )

    fun toolDefinition(): LlmToolDefinition = LlmToolDefinition(
        name = TOOL_NAME,
        description = "获取手机当前本地日期时间（含时区、中文星期、是否工作日/周末、Unix 毫秒）。用于理解「明天、下周三、半小时后」等相对时间。",
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {}
        },
    )

    fun snapshot(now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): LlmCurrentTimeSnapshot {
        val zdt = now.atZone(zone)
        val dow = zdt.dayOfWeek.value // 1=Mon .. 7=Sun
        val weekday = weekdayZh[dow - 1]
        val dayKind = when (dow) {
            in 1..5 -> "工作日"
            else -> "周末"
        }
        val tz = zone.id
        val wall = formatter24.format(zdt)
        val epoch = now.toEpochMilli()
        val promptLine = "当前本地时间：$wall（$tz，$weekday，$dayKind，epoch_ms=$epoch）。请据此解析用户说的相对时间。"
        val toolJsonLine = buildString {
            append("epoch_ms=$epoch; timezone=$tz; datetime_24h=$wall; weekday_zh=$weekday; day_kind=$dayKind")
        }
        return LlmCurrentTimeSnapshot(
            epochMillis = epoch,
            timeZoneId = tz,
            dateTime24 = wall,
            weekdayZh = weekday,
            dayKindZh = dayKind,
            promptLine = promptLine,
            toolJsonLine = toolJsonLine,
        )
    }

    fun executeTool(): String = snapshot().toolJsonLine

    fun systemPromptSnippet(now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String =
        snapshot(now, zone).promptLine
}