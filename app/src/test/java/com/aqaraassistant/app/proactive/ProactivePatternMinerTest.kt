package com.aqaraassistant.app.proactive

import com.aqaraassistant.app.storage.AiSceneAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProactivePatternMinerTest {

    @Test
    fun minesRepeatingEveningLightPattern() {
        val action = AiSceneAction(deviceQuery = "客厅灯", power = "on", brightness = 40)
        val key = ProactivePatternMiner.actionKeyDevice(action)
        val logs = (1..4).map { i ->
            ProactiveOperationLogEntry(
                weekday = 1,
                minuteOfDay = 20 * 60 + 5 + i,
                kind = ProactiveOperationKind.DEVICE_CONTROL,
                actionKey = key,
                deviceAction = action,
                context = ProactiveContextSnapshot(wifiSsid = "HomeWiFi"),
            )
        }
        val patterns = ProactivePatternMiner.mine(logs, minCount = 3, minConfidence = 0.5f)
        assertEquals(1, patterns.size)
        assertTrue(patterns.first().confidence >= 0.55f)
        assertEquals("HomeWiFi", patterns.first().contextWifi)
    }

    @Test
    fun habitTimeMatchWithinWindow() {
        val pattern = MinedProactivePattern(
            patternKey = "x",
            kind = ProactiveOperationKind.DEVICE_CONTROL,
            deviceAction = null,
            sceneId = null,
            sceneName = null,
            typicalHour = 21,
            typicalMinute = 0,
            weekdays = setOf(1),
            contextWifi = null,
            contextBluetooth = null,
            occurrences = 4,
            confidence = 0.7f,
        )
        assertTrue(ProactivePatternMiner.matchesHabitTime(pattern, weekday = 1, minuteOfDay = 21 * 60 + 20))
    }
}