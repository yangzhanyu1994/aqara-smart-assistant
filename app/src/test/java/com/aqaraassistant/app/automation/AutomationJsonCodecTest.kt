package com.aqaraassistant.app.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class AutomationJsonCodecTest {

    @Test
    fun roundTripPhoneRule() {
        val original = LocalAutomationRule(
            name = "车库灯",
            trigger = AutomationTrigger(
                kind = AutomationTriggerKind.BLUETOOTH,
                bluetooth = AutomationBluetoothTrigger("AA:BB:CC:DD:EE:FF", "车载", onConnect = true),
            ),
            actions = listOf(
                AutomationAction(
                    kind = AutomationActionKind.DEVICE_CONTROL,
                    device = AutomationDeviceAction("车库灯", power = "on"),
                ),
            ),
            cooldownSeconds = 120,
        )
        val encoded = AutomationJsonCodec.encodeRules(listOf(original))
        val decoded = AutomationJsonCodec.decodeRules(encoded).single()
        assertEquals(original.name, decoded.name)
        assertEquals(original.trigger.kind, decoded.trigger.kind)
        assertEquals("AA:BB:CC:DD:EE:FF", decoded.trigger.bluetooth?.deviceAddress)
        assertEquals(120, decoded.cooldownSeconds)
    }

    @Test
    fun legacyRuleWithoutConditionsArrayStillDecodes() {
        val legacyJson = """
            [{
              "name":"旧规则",
              "trigger":{"kind":"WIFI","wifi":{"ssid":"Home","onConnect":true}},
              "constraints":[{"kind":"TIME_WINDOW","timeWindow":{"startHour":22,"startMinute":0,"endHour":6,"endMinute":0}}],
              "actions":[{"kind":"SPEAK","speakText":"hi"}]
            }]
        """.trimIndent()
        val decoded = AutomationJsonCodec.decodeRules(legacyJson).single()
        assertEquals(2, AutomationRuleCompat.resolvedConditions(decoded).size)
        val round = AutomationJsonCodec.decodeRules(AutomationJsonCodec.encodeRules(listOf(decoded))).single()
        assertEquals(2, round.conditions.size)
        assertEquals(AutomationActionKind.SPEAK, round.actions.single().kind)
    }

    @Test
    fun delayActionRoundTrip() {
        val rule = LocalAutomationRule(
            name = "delay",
            trigger = AutomationTrigger(AutomationTriggerKind.TIME, time = AutomationTimeTrigger(9, 0)),
            conditions = listOf(
                AutomationCondition(AutomationConditionKind.TIME, time = AutomationTimeTrigger(9, 0)),
            ),
            actions = listOf(
                AutomationAction(kind = AutomationActionKind.DELAY, delayMinutes = 1, delaySeconds = 30),
                AutomationAction(kind = AutomationActionKind.SPEAK, speakText = "ok"),
            ),
        )
        val decoded = AutomationJsonCodec.decodeRules(AutomationJsonCodec.encodeRules(listOf(rule))).single()
        assertEquals(1, decoded.actions.first().delayMinutes)
        assertEquals(30, decoded.actions.first().delaySeconds)
    }

    @Test
    fun parseAiSceneJson() {
        val draft = AiSceneAiCodegen.parseLlmJson(
            """{"name":"会客","actions":[{"device_query":"客厅灯","action":"on","brightness":80}]}""",
        )
        assertNotNull(draft.scene)
        assertEquals("会客", draft.scene?.name)
        assertEquals(1, draft.scene?.actions?.size)
    }
}