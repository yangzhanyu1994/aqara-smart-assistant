package com.aqaraassistant.app.proactive

import com.aqaraassistant.app.storage.AiSceneAction
import kotlin.math.abs

object ProactivePatternMiner {

    fun mine(
        logs: List<ProactiveOperationLogEntry>,
        minCount: Int = ProactiveIntelligencePrefs.DEFAULT_MIN_PATTERN_COUNT,
        minConfidence: Float = ProactiveIntelligencePrefs.DEFAULT_MIN_CONFIDENCE,
    ): List<MinedProactivePattern> {
        if (logs.size < minCount) return emptyList()
        return logs.groupBy { it.actionKey }
            .mapNotNull { (_, group) -> buildPattern(group, minCount, minConfidence) }
            .sortedByDescending { it.confidence }
    }

    internal fun buildPattern(
        group: List<ProactiveOperationLogEntry>,
        minCount: Int,
        minConfidence: Float,
    ): MinedProactivePattern? {
        if (group.size < minCount) return null
        val sample = group.first()
        val minutes = group.map { it.minuteOfDay }
        val medianMinute = minutes.sorted()[minutes.size / 2]
        val weekdayCounts = group.groupingBy { it.weekday }.eachCount()
        val topWeekdays = weekdayCounts.entries
            .filter { it.value >= (group.size + 2) / 3 }
            .map { it.key }
            .toSet()
            .ifEmpty { weekdayCounts.keys }
        val wifiMode = modeString(group.mapNotNull { it.context.wifiSsid?.takeIf { s -> s.isNotBlank() } })
        val btMode = modeString(
            group.mapNotNull {
                it.context.bluetoothName?.takeIf { n -> n.isNotBlank() }
                    ?: it.context.bluetoothAddress?.takeIf { a -> a.isNotBlank() }
            },
        )
        val timeSpread = minutes.maxOrNull()!! - minutes.minOrNull()!!
        if (timeSpread > 120) return null
        var confidence = (group.size.coerceAtMost(8).toFloat() / 8f) * 0.55f
        if (wifiMode != null && group.count { it.context.wifiSsid.equals(wifiMode, true) } >= minCount) {
            confidence += 0.15f
        }
        if (btMode != null) confidence += 0.1f
        if (topWeekdays.size <= 3) confidence += 0.08f
        confidence = confidence.coerceIn(0f, 1f)
        if (confidence < minConfidence) return null
        return MinedProactivePattern(
            patternKey = sample.actionKey,
            kind = sample.kind,
            deviceAction = sample.deviceAction,
            sceneId = sample.sceneId,
            sceneName = sample.sceneName,
            typicalHour = medianMinute / 60,
            typicalMinute = medianMinute % 60,
            weekdays = topWeekdays,
            contextWifi = wifiMode,
            contextBluetooth = btMode,
            occurrences = group.size,
            confidence = confidence,
        )
    }

    fun matchesHabitTime(pattern: MinedProactivePattern, weekday: Int, minuteOfDay: Int): Boolean {
        if (pattern.weekdays.isNotEmpty() && weekday !in pattern.weekdays) return false
        val target = pattern.typicalHour * 60 + pattern.typicalMinute
        return abs(minuteOfDay - target) <= ProactiveIntelligencePrefs.HABIT_TIME_WINDOW_MINUTES
    }

    fun actionKeyDevice(action: AiSceneAction): String {
        val power = action.power?.lowercase().orEmpty()
        return "dev:${action.deviceQuery}:${action.roomName.orEmpty()}:$power:${action.brightness}:${action.colorTempKelvin}"
    }

    fun actionKeyScene(sceneId: String?, sceneName: String?): String =
        "scene:${sceneId.orEmpty()}:${sceneName.orEmpty()}"

    private fun modeString(values: List<String>): String? {
        if (values.isEmpty()) return null
        return values.groupingBy { it.lowercase() }.eachCount().maxByOrNull { it.value }?.key
    }
}