package com.aqaraassistant.app.proactive

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ProactiveRateLimiterTest {

    @Test
    fun respectsDailyPushCap() {
        val prefs = ProactiveIntelligencePrefs(dailyPushLimit = 3)
        val ledger = ProactivePushLedger(pushesToday = 3, dayKey = ProactiveRateLimiter.dayKey())
        assertFalse(ProactiveRateLimiter.canOfferRecommendation(prefs, ledger, patternPenalty = 0f))
    }

    @Test
    fun doNotDisturbOvernight() {
        val prefs = ProactiveIntelligencePrefs(dndStartHour = 22, dndEndHour = 8)
        val zone = ZoneId.of("Asia/Shanghai")
        val late = ZonedDateTime.of(2026, 12, 5, 23, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertTrue(ProactiveRateLimiter.inDoNotDisturb(prefs, late, zone))
        val noon = ZonedDateTime.of(2026, 12, 5, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertFalse(ProactiveRateLimiter.inDoNotDisturb(prefs, noon, zone))
    }

    @Test
    fun blockedPatternNeverOffers() {
        val prefs = ProactiveIntelligencePrefs()
        val ledger = ProactivePushLedger()
        assertFalse(ProactiveRateLimiter.canOfferRecommendation(prefs, ledger, patternPenalty = 1f))
    }
}