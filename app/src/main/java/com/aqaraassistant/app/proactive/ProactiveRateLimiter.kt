package com.aqaraassistant.app.proactive

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

data class ProactivePushLedger(
    val pushesToday: Int = 0,
    val dayKey: String = "",
)

object ProactiveRateLimiter {

    fun dayKey(nowMs: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
        val z = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone)
        return "${z.year}-${z.monthValue}-${z.dayOfMonth}"
    }

    fun inDoNotDisturb(prefs: ProactiveIntelligencePrefs, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val hour = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone).hour
        val start = prefs.dndStartHour
        val end = prefs.dndEndHour
        return if (start < end) {
            hour in start until end
        } else {
            hour >= start || hour < end
        }
    }

    fun canOfferRecommendation(
        prefs: ProactiveIntelligencePrefs,
        ledger: ProactivePushLedger,
        patternPenalty: Float,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        if (!prefs.enabled) return false
        if (inDoNotDisturb(prefs, nowMs, zone)) return false
        if (patternPenalty >= 1f) return false
        val today = dayKey(nowMs, zone)
        val count = if (ledger.dayKey == today) ledger.pushesToday else 0
        return count < prefs.dailyPushLimit
    }

    fun recordPush(ledger: ProactivePushLedger, nowMs: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): ProactivePushLedger {
        val today = dayKey(nowMs, zone)
        return if (ledger.dayKey == today) {
            ledger.copy(pushesToday = ledger.pushesToday + 1)
        } else {
            ProactivePushLedger(pushesToday = 1, dayKey = today)
        }
    }
}