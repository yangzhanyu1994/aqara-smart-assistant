package com.aqaraassistant.app.time

import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LlmCurrentTimeTest {

    @Test
    fun formatsWeekdayAndWorkdayInShanghai() {
        // 2026-12-07 is Monday in Asia/Shanghai
        val instant = Instant.parse("2026-12-07T02:30:00Z")
        val snap = LlmCurrentTime.snapshot(instant, ZoneId.of("Asia/Shanghai"))
        assertEquals("星期一", snap.weekdayZh)
        assertEquals("工作日", snap.dayKindZh)
        assertEquals("2026-12-07 10:30:00", snap.dateTime24)
        assertTrue(snap.toolJsonLine.contains("epoch_ms="))
        assertTrue(snap.promptLine.contains("Asia/Shanghai"))
    }

    @Test
    fun weekendLabelOnSunday() {
        val instant = Instant.parse("2026-12-06T12:00:00Z")
        val snap = LlmCurrentTime.snapshot(instant, ZoneId.of("Asia/Shanghai"))
        assertEquals("星期日", snap.weekdayZh)
        assertEquals("周末", snap.dayKindZh)
    }
}