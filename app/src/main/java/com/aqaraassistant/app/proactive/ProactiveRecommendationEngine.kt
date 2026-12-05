package com.aqaraassistant.app.proactive

import com.aqaraassistant.app.storage.MemoryGraphTriple

object ProactiveRecommendationEngine {

    fun pickRecommendation(
        patterns: List<MinedProactivePattern>,
        trigger: ProactiveTriggerKind,
        weekday: Int,
        minuteOfDay: Int,
        context: ProactiveContextSnapshot,
        feedbackPenalty: (String) -> Float,
        memoryTriples: List<MemoryGraphTriple>,
        prefs: ProactiveIntelligencePrefs,
    ): ProactiveRecommendation? {
        val candidates = patterns.mapNotNull { pattern ->
            if (feedbackPenalty(pattern.patternKey) >= 1f) return@mapNotNull null
            if (!triggerMatches(pattern, trigger, weekday, minuteOfDay, context)) return@mapNotNull null
            val adjusted = pattern.confidence * (1f - feedbackPenalty(pattern.patternKey).coerceIn(0f, 0.9f))
            if (adjusted < prefs.minConfidence) return@mapNotNull null
            pattern to adjusted
        }.sortedByDescending { it.second }
        val (best, conf) = candidates.firstOrNull() ?: return null
        val enriched = enrichFromMemory(best, memoryTriples)
        val copy = ProactiveCopyTemplates.build(enriched, trigger)
        return ProactiveRecommendation(
            patternKey = enriched.patternKey,
            title = copy.first,
            body = copy.second,
            confidence = conf,
            triggerKind = trigger,
            action = ProactiveProposedAction(
                kind = enriched.kind,
                deviceAction = enriched.deviceAction,
                sceneId = enriched.sceneId,
                sceneName = enriched.sceneName,
            ),
            typicalHour = enriched.typicalHour,
            typicalMinute = enriched.typicalMinute,
            weekdays = enriched.weekdays,
            contextWifi = enriched.contextWifi,
            contextBluetooth = enriched.contextBluetooth,
        )
    }

    private fun triggerMatches(
        pattern: MinedProactivePattern,
        trigger: ProactiveTriggerKind,
        weekday: Int,
        minuteOfDay: Int,
        context: ProactiveContextSnapshot,
    ): Boolean = when (trigger) {
        ProactiveTriggerKind.HABIT_TIME ->
            ProactivePatternMiner.matchesHabitTime(pattern, weekday, minuteOfDay)
        ProactiveTriggerKind.WIFI_CONNECTED ->
            pattern.contextWifi != null && pattern.contextWifi.equals(context.wifiSsid, ignoreCase = true)
        ProactiveTriggerKind.BLUETOOTH_CONNECTED ->
            pattern.contextBluetooth != null && (
                pattern.contextBluetooth.equals(context.bluetoothName, true) ||
                    pattern.contextBluetooth.equals(context.bluetoothAddress, true)
                )
        ProactiveTriggerKind.GEOFENCE_ENTER ->
            pattern.contextWifi != null || pattern.occurrences >= ProactiveIntelligencePrefs.DEFAULT_MIN_PATTERN_COUNT
        ProactiveTriggerKind.SENSOR_ACTIVITY -> pattern.occurrences >= ProactiveIntelligencePrefs.DEFAULT_MIN_PATTERN_COUNT
    }

    private fun enrichFromMemory(
        pattern: MinedProactivePattern,
        triples: List<MemoryGraphTriple>,
    ): MinedProactivePattern {
        if (pattern.kind != ProactiveOperationKind.DEVICE_CONTROL || pattern.deviceAction == null) return pattern
        val deviceQuery = pattern.deviceAction.deviceQuery
        val lightPrefs = triples.filter {
            it.subject.contains(deviceQuery, true) ||
                it.target.contains(deviceQuery, true) ||
                it.detail.contains(deviceQuery, true)
        }
        var brightness = pattern.deviceAction.brightness
        var kelvin = pattern.deviceAction.colorTempKelvin
        for (t in lightPrefs) {
            val detail = t.detail + t.target
            Regex("(\\d{1,3})%").find(detail)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { brightness = it }
            Regex("(\\d{3,5})K", RegexOption.IGNORE_CASE).find(detail)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
                kelvin = it
            }
        }
        if (brightness == pattern.deviceAction.brightness && kelvin == pattern.deviceAction.colorTempKelvin) {
            return pattern
        }
        return pattern.copy(
            deviceAction = pattern.deviceAction.copy(brightness = brightness, colorTempKelvin = kelvin),
        )
    }
}