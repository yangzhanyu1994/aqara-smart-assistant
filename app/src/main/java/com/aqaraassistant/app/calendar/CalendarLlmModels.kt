package com.aqaraassistant.app.calendar

import com.aqaraassistant.llm.LlmToolDefinition
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

data class CalendarEventsQuery(
    val beginEpochMs: Long,
    val endEpochMs: Long,
    val keyword: String?,
    val calendarIds: Set<Long>,
    val limit: Int,
) {
    companion object {
        const val DEFAULT_RANGE_DAYS: Long = 7
        const val DEFAULT_LIMIT: Int = 40
        const val MAX_LIMIT: Int = 120
    }
}

data class CalendarListItem(
    val id: Long,
    val displayName: String,
    val accountName: String,
)

data class CalendarEventItem(
    val title: String,
    val beginEpochMs: Long,
    val endEpochMs: Long,
    val allDay: Boolean,
    val location: String,
    val description: String,
    val calendarName: String,
)

object CalendarLlmTools {
    const val READ_EVENTS_TOOL: String = "read_calendar_events"
    const val LIST_CALENDARS_TOOL: String = "list_calendars"

    private val wallClockFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val dayFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    fun readEventsDefinition(): LlmToolDefinition = LlmToolDefinition(
        name = READ_EVENTS_TOOL,
        description = "只读查询手机系统日历日程（CalendarContract.Instances），默认从今天开始到未来 7 天。需要 READ_CALENDAR 权限。",
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("begin_epoch_ms") {
                    put("type", "integer")
                    put("description", "范围起始 Unix 毫秒，可选，默认今天 00:00 本地")
                }
                putJsonObject("end_epoch_ms") {
                    put("type", "integer")
                    put("description", "范围结束 Unix 毫秒，可选，默认起始 +7 天")
                }
                putJsonObject("keyword") {
                    put("type", "string")
                    put("description", "按标题/地点/描述关键词过滤，可选")
                }
                putJsonObject("calendar_ids") {
                    put("type", "array")
                    put("description", "限定日历 ID（来自 list_calendars），可选")
                    putJsonObject("items") { put("type", "integer") }
                }
                putJsonObject("limit") {
                    put("type", "integer")
                    put("description", "返回条数上限，默认 40")
                }
            }
        },
    )

    fun listCalendarsDefinition(): LlmToolDefinition = LlmToolDefinition(
        name = LIST_CALENDARS_TOOL,
        description = "列出手机上可见的系统日历账户（只读），用于 read_calendar_events 的 calendar_ids 过滤。需要 READ_CALENDAR 权限。",
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {}
        },
    )

    fun parseEventsQuery(
        args: JsonObject,
        zone: ZoneId,
        now: Instant = Instant.now(),
    ): CalendarEventsQuery {
        val today = now.atZone(zone).toLocalDate()
        val todayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val defaultEnd = today.plusDays(CalendarEventsQuery.DEFAULT_RANGE_DAYS)
            .atStartOfDay(zone).toInstant().toEpochMilli()
        val begin = (args["begin_epoch_ms"] as? JsonPrimitive)?.content?.toLongOrNull() ?: todayStart
        var end = (args["end_epoch_ms"] as? JsonPrimitive)?.content?.toLongOrNull() ?: defaultEnd
        if (end <= begin) end = begin + java.util.concurrent.TimeUnit.DAYS.toMillis(1)
        val keyword = (args["keyword"] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }
        val ids = (args["calendar_ids"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull {
            (it as? JsonPrimitive)?.content?.toLongOrNull()
        }?.toSet().orEmpty()
        val limit = ((args["limit"] as? JsonPrimitive)?.content?.toIntOrNull()
            ?: CalendarEventsQuery.DEFAULT_LIMIT)
            .coerceIn(1, CalendarEventsQuery.MAX_LIMIT)
        return CalendarEventsQuery(
            beginEpochMs = begin,
            endEpochMs = end,
            keyword = keyword,
            calendarIds = ids,
            limit = limit,
        )
    }

    fun matchesKeyword(event: CalendarEventItem, keyword: String): Boolean {
        val k = keyword.lowercase()
        return event.title.lowercase().contains(k) ||
            event.location.lowercase().contains(k) ||
            event.description.lowercase().contains(k)
    }

    fun filterEvents(
        events: List<CalendarEventItem>,
        query: CalendarEventsQuery,
    ): List<CalendarEventItem> {
        var list = events.filter { it.beginEpochMs < query.endEpochMs && it.endEpochMs > query.beginEpochMs }
        if (query.calendarIds.isNotEmpty()) {
            // calendar id filter applied at query layer; keep for tests
        }
        val kw = query.keyword
        if (!kw.isNullOrBlank()) {
            list = list.filter { matchesKeyword(it, kw) }
        }
        return list.take(query.limit)
    }

    fun formatEventLine(event: CalendarEventItem, zone: ZoneId): String {
        val start = formatWhen(event.beginEpochMs, event.allDay, zone)
        val end = formatWhen(event.endEpochMs, event.allDay, zone)
        val loc = event.location.takeIf { it.isNotBlank() }?.let { " @ $it" }.orEmpty()
        val desc = event.description.takeIf { it.isNotBlank() }?.let { "｜${it.take(120)}" }.orEmpty()
        val cal = event.calendarName.takeIf { it.isNotBlank() }?.let { "（${it}）" }.orEmpty()
        val allDayTag = if (event.allDay) "[全天]" else ""
        return "${event.title}$cal$allDayTag $start — $end$loc$desc"
    }

    fun formatCalendarLine(item: CalendarListItem): String =
        "id=${item.id} · ${item.displayName} · ${item.accountName}"

    private fun formatWhen(epochMs: Long, allDay: Boolean, zone: ZoneId): String {
        val zdt = Instant.ofEpochMilli(epochMs).atZone(zone)
        return if (allDay) dayFmt.format(zdt) else wallClockFmt.format(zdt)
    }
}