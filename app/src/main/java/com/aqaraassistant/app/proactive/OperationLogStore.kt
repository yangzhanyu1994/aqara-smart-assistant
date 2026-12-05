package com.aqaraassistant.app.proactive

import android.content.Context
class OperationLogStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun entries(): List<ProactiveOperationLogEntry> {
        val raw = prefs.getString(KEY_LOG, null) ?: return emptyList()
        return runCatching { ProactiveJsonCodec.decodeLogs(raw) }.getOrDefault(emptyList())
    }

    fun append(entry: ProactiveOperationLogEntry) {
        val merged = (listOf(entry) + entries()).take(MAX_ENTRIES)
        prefs.edit().putString(KEY_LOG, ProactiveJsonCodec.encodeLogs(merged)).apply()
    }

    fun clearAll() {
        prefs.edit().remove(KEY_LOG).apply()
    }

    companion object {
        private const val PREFS = "aqara_proactive_ops_v102"
        private const val KEY_LOG = "operation_log"
        private const val MAX_ENTRIES = 500
    }
}