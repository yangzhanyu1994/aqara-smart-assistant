package com.aqaraassistant.app.automation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class AutomationEvaluatorTest {

    @Test
    fun cooldownBlocksRapidRetrigger() {
        val rule = LocalAutomationRule(
            name = "t",
            trigger = AutomationTrigger(AutomationTriggerKind.TIME, time = AutomationTimeTrigger(8, 0)),
            actions = listOf(AutomationAction(AutomationActionKind.SPEAK, speakText = "hi")),
            cooldownSeconds = 60,
            lastTriggeredAtMs = 1_000L,
        )
        assertFalse(AutomationEvaluator.canFireAfterCooldown(rule, nowMs = 10_000L))
        assertTrue(AutomationEvaluator.canFireAfterCooldown(rule, nowMs = 70_000L))
    }

    @Test
    fun sensorDebounceRequiresChange() {
        val rule = LocalAutomationRule(
            name = "s",
            trigger = AutomationTrigger(
                AutomationTriggerKind.AQARA_SENSOR,
                sensor = AutomationSensorTrigger("id", "t", SensorField.TEMPERATURE, SensorCompareOp.GT, "28"),
            ),
            actions = listOf(AutomationAction(AutomationActionKind.NOTIFY, notifyTitle = "t", notifyBody = "b")),
            debounceMs = 30_000L,
            lastTriggeredAtMs = 5_000L,
            lastSensorSnapshot = "temperature=27",
        )
        assertFalse(AutomationEvaluator.sensorValueChangedEnough(rule, "temperature=27", nowMs = 10_000L))
        assertTrue(AutomationEvaluator.sensorValueChangedEnough(rule, "temperature=29", nowMs = 40_000L))
    }

    @Test
    fun temperatureGreaterThan() {
        val trigger = AutomationSensorTrigger("x", "", SensorField.TEMPERATURE, SensorCompareOp.GT, "28")
        assertTrue(AutomationEvaluator.evaluateSensorCondition(trigger, mapOf("temperature" to "29")))
        assertFalse(AutomationEvaluator.evaluateSensorCondition(trigger, mapOf("temperature" to "27")))
    }

    @Test
    fun timeMatchesWeekday() {
        val monday = ZonedDateTime.of(2026, 12, 7, 8, 0, 0, 0, ZoneId.systemDefault())
        val trigger = AutomationTimeTrigger(8, 0, weekdays = setOf(1))
        assertTrue(AutomationEvaluator.timeTriggerMatches(trigger, monday))
        val sunday = monday.plusDays(6)
        assertFalse(AutomationEvaluator.timeTriggerMatches(trigger, sunday))
    }

    @Test
    fun geofenceEnterTransition() {
        val g = AutomationGeofenceTrigger(0.0, 0.0, 200f, onEnter = true)
        assertTrue(AutomationEvaluator.geofenceTriggered(g, 0.0, 0.0, wasInside = false))
        assertFalse(AutomationEvaluator.geofenceTriggered(g, 0.0, 0.0, wasInside = true))
    }
}