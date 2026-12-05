package com.aqaraassistant.app.automation

import android.content.Context
import android.content.SharedPreferences

class AutomationRuleStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun rules(): List<LocalAutomationRule> {
        val raw = prefs.getString(KEY_RULES, null) ?: return emptyList()
        return AutomationJsonCodec.decodeRules(raw)
    }

    fun saveRules(list: List<LocalAutomationRule>) {
        prefs.edit().putString(KEY_RULES, AutomationJsonCodec.encodeRules(list)).apply()
    }

    fun upsert(rule: LocalAutomationRule): List<LocalAutomationRule> {
        val updated = listOf(rule) + rules().filterNot { it.id == rule.id }
        saveRules(updated)
        return updated
    }

    fun delete(id: String): List<LocalAutomationRule> {
        val updated = rules().filterNot { it.id == id }
        saveRules(updated)
        return updated
    }

    fun toggle(id: String, enabled: Boolean): List<LocalAutomationRule> {
        val updated = rules().map { if (it.id == id) it.copy(enabled = enabled) else it }
        saveRules(updated)
        return updated
    }

    fun markTriggered(id: String, atMs: Long, sensorSnapshot: String? = null): List<LocalAutomationRule> {
        val updated = rules().map { rule ->
            if (rule.id == id) {
                rule.copy(
                    lastTriggeredAtMs = atMs,
                    lastSensorSnapshot = sensorSnapshot ?: rule.lastSensorSnapshot,
                )
            } else rule
        }
        saveRules(updated)
        return updated
    }

    fun runtimeConfig(): AutomationRuntimeConfig {
        val interval = prefs.getInt(KEY_SENSOR_POLL_SEC, 60).coerceIn(30, 600)
        return AutomationRuntimeConfig(sensorPollIntervalSeconds = interval)
    }

    fun setSensorPollIntervalSeconds(seconds: Int) {
        prefs.edit().putInt(KEY_SENSOR_POLL_SEC, seconds.coerceIn(30, 600)).apply()
    }

    private companion object {
        const val PREFS_NAME = "aqara_local_automations_v102"
        const val KEY_RULES = "rules_v1"
        const val KEY_SENSOR_POLL_SEC = "sensor_poll_sec"
    }
}