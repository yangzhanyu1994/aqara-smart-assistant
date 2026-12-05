package com.aqaraassistant.app.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualAutomationFormTest {

    @Test
    fun buildsGeofenceWithMultipleActions() {
        val result = ManualAutomationForm.build(
            ManualAutomationForm.Input(
                name = "回家开灯",
                conditions = listOf(
                    ManualAutomationForm.ConditionLine(
                        type = ManualAutomationForm.ConditionType.GEOFENCE,
                        geoLat = "31.2",
                        geoLon = "121.5",
                        geoRadius = "200",
                        geoOnEnter = true,
                    ),
                ),
                actions = listOf(
                    ManualAutomationForm.ActionLine(type = ManualAutomationForm.ActionType.DEVICE, deviceQuery = "客厅灯"),
                    ManualAutomationForm.ActionLine(type = ManualAutomationForm.ActionType.DEVICE, deviceQuery = "玄关灯"),
                ),
            ),
        )
        assertTrue(result.isSuccess)
        val rule = result.getOrThrow()
        assertEquals(2, rule.actions.size)
        assertEquals(200f, rule.conditions.single().geofence!!.radiusMeters)
    }

    @Test
    fun roundTripsSceneSpeakAndDelayActions() {
        val built = ManualAutomationForm.build(
            ManualAutomationForm.Input(
                name = "复合",
                conditions = listOf(
                    ManualAutomationForm.ConditionLine(
                        type = ManualAutomationForm.ConditionType.WIFI,
                        wifiSsid = "Home",
                        wifiOnConnect = false,
                    ),
                    ManualAutomationForm.ConditionLine(
                        type = ManualAutomationForm.ConditionType.TIME_WINDOW,
                        windowStart = "22:00",
                        windowEnd = "06:00",
                    ),
                ),
                conditionLogic = AutomationConstraintLogic.OR,
                actions = listOf(
                    ManualAutomationForm.ActionLine(type = ManualAutomationForm.ActionType.SCENE, sceneName = "回家"),
                    ManualAutomationForm.ActionLine(type = ManualAutomationForm.ActionType.SPEAK, speakText = "欢迎"),
                    ManualAutomationForm.ActionLine(type = ManualAutomationForm.ActionType.DELAY, delaySeconds = "5"),
                    ManualAutomationForm.ActionLine(type = ManualAutomationForm.ActionType.NOTIFY, notifyTitle = "t", notifyBody = "b"),
                ),
            ),
        ).getOrThrow()
        val input = ManualAutomationForm.fromRule(built)
        assertEquals(2, input.conditions.size)
        assertEquals(AutomationConstraintLogic.OR, input.conditionLogic)
        assertEquals(4, input.actions.size)
        assertEquals(ManualAutomationForm.ActionType.SPEAK, input.actions[1].type)
        assertEquals("欢迎", input.actions[1].speakText)
    }
}