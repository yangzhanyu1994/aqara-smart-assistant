package com.aqaraassistant.app.calendar

import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

class CalendarLlmToolsTest {

    @Test
    fun parseDefaultRangeWhenArgsEmpty() {
        val zone = ZoneId.of("Asia/Shanghai")
        val fixedNow = java.time.Instant.parse("2026-12-07T04:00:00Z")
        val query = CalendarLlmTools.parseEventsQuery(buildJsonObject {}, zone, fixedNow)
        val expectedStart = java.time.LocalDate.of(2026, 12, 7)
            .atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(expectedStart, query.beginEpochMs)
        assertTrue(query.endEpochMs > query.beginEpochMs)
        assertEquals(CalendarEventsQuery.DEFAULT_LIMIT, query.limit)
    }

    @Test
    fun keywordFiltersEvents() {
        val events = listOf(
            CalendarEventItem("团队周会", 1, 2, false, "会议室", "", "工作"),
            CalendarEventItem("健身", 3, 4, false, "", "", "个人"),
        )
        val filtered = CalendarLlmTools.filterEvents(
            events,
            CalendarEventsQuery(0, 10, keyword = "周会", calendarIds = emptySet(), limit = 10),
        )
        assertEquals(1, filtered.size)
        assertEquals("团队周会", filtered[0].title)
    }

    @Test
    fun formatEventLineIncludesAllDayAndCalendar() {
        val zone = ZoneId.of("UTC")
        val line = CalendarLlmTools.formatEventLine(
            CalendarEventItem(
                title = "假期",
                beginEpochMs = java.time.LocalDate.of(2026, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli(),
                endEpochMs = java.time.LocalDate.of(2026, 1, 2).atStartOfDay(zone).toInstant().toEpochMilli(),
                allDay = true,
                location = "",
                description = "新年快乐",
                calendarName = "个人",
            ),
            zone,
        )
        assertTrue(line.contains("[全天]"))
        assertTrue(line.contains("个人"))
        assertTrue(line.contains("假期"))
    }

    @Test
    fun parseCalendarIdFilter() {
        val args = buildJsonObject {
            put("calendar_ids", buildJsonArray {
                add(JsonPrimitive(7))
                add(JsonPrimitive(9))
            })
            put("limit", JsonPrimitive(5))
        }
        val query = CalendarLlmTools.parseEventsQuery(args, ZoneId.of("UTC"))
        assertEquals(setOf(7L, 9L), query.calendarIds)
        assertEquals(5, query.limit)
    }
}