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
                triggerKind = AutomationTriggerKind.GEOFENCE,
                geoLat = "31.2",
                geoLon = "121.5",
                geoRadius = "200",
                geoOnEnter = true,
                deviceActions = listOf(
                    ManualAutomationForm.DeviceActionLine("客厅灯", powerOn = true),
                    ManualAutomationForm.DeviceActionLine("玄关灯", powerOn = true),
                ),
            ),
        )
        assertTrue(result.isSuccess)
        val rule = result.getOrThrow()
        assertEquals(2, rule.actions.size)
        assertEquals(200f, rule.trigger.geofence!!.radiusMeters)
    }

    @Test
    fun roundTripsThroughFromRule() {
        val built = ManualAutomationForm.build(
            ManualAutomationForm.Input(
                name = "WiFi",
                triggerKind = AutomationTriggerKind.WIFI,
                wifiSsid = "Home",
                wifiOnConnect = false,
                constraintLogic = AutomationConstraintLogic.OR,
                windowStart = "22:00",
                windowEnd = "06:00",
                deviceActions = listOf(ManualAutomationForm.DeviceActionLine("灯")),
            ),
        ).getOrThrow()
        val input = ManualAutomationForm.fromRule(built)
        assertEquals("Home", input.wifiSsid)
        assertEquals(false, input.wifiOnConnect)
        assertEquals(AutomationConstraintLogic.OR, input.constraintLogic)
    }
}