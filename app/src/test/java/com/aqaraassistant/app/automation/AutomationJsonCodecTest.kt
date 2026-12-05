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
    fun parseAiSceneJson() {
        val draft = AiSceneAiCodegen.parseLlmJson(
            """{"name":"会客","actions":[{"device_query":"客厅灯","action":"on","brightness":80}]}""",
        )
        assertNotNull(draft.scene)
        assertEquals("会客", draft.scene?.name)
        assertEquals(1, draft.scene?.actions?.size)
    }
}