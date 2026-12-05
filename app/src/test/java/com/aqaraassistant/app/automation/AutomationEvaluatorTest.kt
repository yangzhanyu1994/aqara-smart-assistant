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

    @Test
    fun geofenceRadiusBoundary() {
        val edgeDist = AutomationEvaluator.haversineMeters(0.0, 0.0, 0.0, 0.0018)
        val g = AutomationGeofenceTrigger(0.0, 0.0, (edgeDist + 10.0).toFloat(), onEnter = true)
        assertTrue(AutomationEvaluator.geofenceTriggered(g, 0.0, 0.0018, wasInside = false))
        assertFalse(AutomationEvaluator.geofenceTriggered(g, 0.0, 0.1, wasInside = false))
    }

    @Test
    fun midnightTimeWindow() {
        val night = java.time.LocalTime.of(23, 30)
        assertTrue(
            AutomationEvaluator.timeWithinWindow(
                night,
                java.time.LocalTime.of(22, 0),
                java.time.LocalTime.of(6, 0),
            ),
        )
        assertFalse(
            AutomationEvaluator.timeWithinWindow(
                java.time.LocalTime.of(12, 0),
                java.time.LocalTime.of(22, 0),
                java.time.LocalTime.of(6, 0),
            ),
        )
    }

    @Test
    fun constraintsOrLogic() {
        val rule = LocalAutomationRule(
            name = "or",
            trigger = AutomationTrigger(AutomationTriggerKind.TIME, time = AutomationTimeTrigger(8, 0)),
            constraintLogic = AutomationConstraintLogic.OR,
            constraints = listOf(
                AutomationConstraint(
                    AutomationConstraintKind.WEEKDAY,
                    weekday = AutomationWeekdayConstraint(setOf(7)),
                ),
                AutomationConstraint(
                    AutomationConstraintKind.TIME_WINDOW,
                    timeWindow = AutomationTimeWindowConstraint(22, 0, 23, 0),
                ),
            ),
            actions = listOf(AutomationAction(AutomationActionKind.SPEAK, speakText = "hi")),
        )
        val saturdayNoon = ZonedDateTime.of(2026, 12, 5, 12, 0, 0, 0, ZoneId.systemDefault())
        val saturdayNight = ZonedDateTime.of(2026, 12, 5, 22, 30, 0, 0, ZoneId.systemDefault())
        assertFalse(AutomationEvaluator.constraintsMet(rule, saturdayNoon))
        assertTrue(AutomationEvaluator.constraintsMet(rule, saturdayNight))
    }

    @Test
    fun multiConditionAndRequiresTimeWindowWhenWifiFires() {
        val rule = LocalAutomationRule(
            name = "and-wifi-window",
            trigger = AutomationTrigger(AutomationTriggerKind.WIFI, wifi = AutomationWifiTrigger("Home", true)),
            conditions = listOf(
                AutomationCondition(AutomationConditionKind.WIFI, wifi = AutomationWifiTrigger("Home", true)),
                AutomationCondition(
                    AutomationConditionKind.TIME_WINDOW,
                    timeWindow = AutomationTimeWindowConstraint(22, 0, 23, 0),
                ),
            ),
            constraintLogic = AutomationConstraintLogic.AND,
            actions = listOf(AutomationAction(AutomationActionKind.SPEAK, speakText = "hi")),
        )
        val night = java.time.ZonedDateTime.of(2026, 12, 5, 22, 30, 0, 0, java.time.ZoneId.systemDefault())
        val noon = java.time.ZonedDateTime.of(2026, 12, 5, 12, 0, 0, 0, java.time.ZoneId.systemDefault())
        val state = AutomationStateContext(wifiSsid = "Home", wifiConnected = true)
        assertTrue(AutomationRuleLogic.shouldFireAfterEvent(rule, firedConditionIndex = 0, now = night, state = state))
        assertFalse(AutomationRuleLogic.shouldFireAfterEvent(rule, firedConditionIndex = 0, now = noon, state = state))
    }

    @Test
    fun multiConditionOrSkipsOtherStateChecks() {
        val rule = LocalAutomationRule(
            name = "or",
            trigger = AutomationTrigger(AutomationTriggerKind.WIFI, wifi = AutomationWifiTrigger("Home", true)),
            conditions = listOf(
                AutomationCondition(AutomationConditionKind.WIFI, wifi = AutomationWifiTrigger("Home", true)),
                AutomationCondition(
                    AutomationConditionKind.TIME_WINDOW,
                    timeWindow = AutomationTimeWindowConstraint(22, 0, 23, 0),
                ),
            ),
            constraintLogic = AutomationConstraintLogic.OR,
            actions = listOf(AutomationAction(AutomationActionKind.SPEAK, speakText = "hi")),
        )
        val noon = java.time.ZonedDateTime.of(2026, 12, 5, 12, 0, 0, 0, java.time.ZoneId.systemDefault())
        val state = AutomationStateContext(wifiSsid = "Home", wifiConnected = true)
        assertTrue(AutomationRuleLogic.shouldFireAfterEvent(rule, firedConditionIndex = 0, now = noon, state = state))
    }

    @Test
    fun constraintsAndLogicFailsWhenOneMissing() {
        val rule = LocalAutomationRule(
            name = "and",
            trigger = AutomationTrigger(AutomationTriggerKind.TIME, time = AutomationTimeTrigger(8, 0)),
            constraintLogic = AutomationConstraintLogic.AND,
            constraints = listOf(
                AutomationConstraint(
                    AutomationConstraintKind.WEEKDAY,
                    weekday = AutomationWeekdayConstraint(setOf(1)),
                ),
                AutomationConstraint(
                    AutomationConstraintKind.TIME_WINDOW,
                    timeWindow = AutomationTimeWindowConstraint(22, 0, 23, 0),
                ),
            ),
            actions = listOf(AutomationAction(AutomationActionKind.SPEAK, speakText = "hi")),
        )
        val mondayNoon = ZonedDateTime.of(2026, 12, 7, 12, 0, 0, 0, ZoneId.systemDefault())
        assertFalse(AutomationEvaluator.constraintsMet(rule, mondayNoon))
    }
}