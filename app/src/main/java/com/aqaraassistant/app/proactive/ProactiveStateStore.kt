package com.aqaraassistant.app.proactive

import android.content.Context

class ProactiveStateStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun activeRecommendations(): List<ProactiveRecommendation> {
        val raw = prefs.getString(KEY_ACTIVE, null) ?: return emptyList()
        return runCatching { ProactiveJsonCodec.decodeRecommendations(raw) }.getOrDefault(emptyList())
    }

    fun saveActiveRecommendations(items: List<ProactiveRecommendation>) {
        prefs.edit().putString(KEY_ACTIVE, ProactiveJsonCodec.encodeRecommendations(items.take(6))).apply()
    }

    fun pushLedger(): ProactivePushLedger = ProactivePushLedger(
        pushesToday = prefs.getInt(KEY_PUSH_COUNT, 0),
        dayKey = prefs.getString(KEY_PUSH_DAY, "").orEmpty(),
    )

    fun savePushLedger(ledger: ProactivePushLedger) {
        prefs.edit()
            .putInt(KEY_PUSH_COUNT, ledger.pushesToday)
            .putString(KEY_PUSH_DAY, ledger.dayKey)
            .apply()
    }

    fun feedbackPenalty(patternKey: String): Float {
        val blocked = prefs.getStringSet(KEY_BLOCKED, emptySet()).orEmpty()
        if (patternKey in blocked) return 1f
        return prefs.getFloat("$KEY_PEN$patternKey", 0f).coerceIn(0f, 0.95f)
    }

    fun recordIgnore(patternKey: String) {
        val current = prefs.getFloat("$KEY_PEN$patternKey", 0f)
        prefs.edit().putFloat("$KEY_PEN$patternKey", (current + 0.25f).coerceAtMost(0.95f)).apply()
    }

    fun blockPattern(patternKey: String) {
        val set = prefs.getStringSet(KEY_BLOCKED, emptySet())?.toMutableSet() ?: mutableSetOf()
        set.add(patternKey)
        prefs.edit().putStringSet(KEY_BLOCKED, set).apply()
    }

    fun clearFeedback() {
        val editor = prefs.edit()
        editor.remove(KEY_BLOCKED)
        prefs.all.keys.filter { it.startsWith(KEY_PEN) }.forEach { editor.remove(it) }
        editor.apply()
    }

    fun lastHabitProbeAtMs(): Long = prefs.getLong(KEY_LAST_HABIT_PROBE, 0L)

    fun markHabitProbe(atMs: Long = System.currentTimeMillis()) {
        prefs.edit().putLong(KEY_LAST_HABIT_PROBE, atMs).apply()
    }

    companion object {
        private const val PREFS = "aqara_proactive_state_v102"
        private const val KEY_ACTIVE = "active_recommendations"
        private const val KEY_PUSH_COUNT = "push_count"
        private const val KEY_PUSH_DAY = "push_day"
        private const val KEY_BLOCKED = "blocked_patterns"
        private const val KEY_PEN = "penalty::"
        private const val KEY_LAST_HABIT_PROBE = "last_habit_probe_ms"
    }
}