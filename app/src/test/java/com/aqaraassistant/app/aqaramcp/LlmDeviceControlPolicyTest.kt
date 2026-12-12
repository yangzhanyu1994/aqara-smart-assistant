package com.aqaraassistant.app.aqaramcp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LlmDeviceControlPolicyTest {
    @Test
    fun mcpJsonWithBusinessErrorIsMarkedFailureForLlm() {
        val (_, message) = LlmDeviceControlPolicy.classifyMcpJson(
            """{"structuredContent":{"result":{"outputs":{"code":"ERROR.DeviceOffline"}}},"isError":false}""",
            "Aqara",
            "device_status_control",
        )
        assertTrue(message.startsWith("【设备控制未确认成功】"))
    }

    @Test
    fun localControlResultWithVerifiedOffIsNotFailure() {
        assertFalse(LlmDeviceControlPolicy.toolResultLooksLikeFailure("「客厅灯」：已关闭"))
    }

    @Test
    fun localControlResultWithUnchangedStateIsFailure() {
        assertTrue(
            LlmDeviceControlPolicy.toolResultLooksLikeFailure("「客厅灯」：已发送指令但核实设备状态未改变，请重试"),
        )
    }

    @Test
    fun recognizesDeviceWriteToolNames() {
        assertTrue(LlmDeviceControlPolicy.isDeviceWriteTool("control_light"))
        assertTrue(LlmDeviceControlPolicy.isDeviceWriteTool("aqara__device_status_control"))
        assertFalse(LlmDeviceControlPolicy.isDeviceWriteTool("aqara__device_status_inquiry"))
    }

    @Test
    fun sanitizeLightControlStripsHallucinatedArgsOnOff() {
        val sanitized = LlmDeviceControlPolicy.sanitizeLightControlArgs(
            action = "off",
            brightness = 100,
            colorTempKelvin = 3000,
            color = "red",
            userPrompt = "把灯都关了",
        )
        assertEquals("off", sanitized.action)
        assertNull(sanitized.brightness)
        assertNull(sanitized.colorTempKelvin)
        assertNull(sanitized.color)
    }

    @Test
    fun sanitizeLightControlKeepsMentionedArgsOnlyWhenSwitchingOn() {
        val withBrightnessOnly = LlmDeviceControlPolicy.sanitizeLightControlArgs(
            action = "on",
            brightness = 30,
            colorTempKelvin = 3000,
            color = null,
            userPrompt = "把客厅主灯打开，亮度调到30%，其他不变",
        )
        assertEquals("on", withBrightnessOnly.action)
        assertEquals(30, withBrightnessOnly.brightness)
        assertNull(withBrightnessOnly.colorTempKelvin)

        val pureOn = LlmDeviceControlPolicy.sanitizeLightControlArgs(
            action = "on",
            brightness = 100,
            colorTempKelvin = 4000,
            color = null,
            userPrompt = "打开客厅主灯",
        )
        assertNull(pureOn.brightness)
        assertNull(pureOn.colorTempKelvin)

        val adjustOnly = LlmDeviceControlPolicy.sanitizeLightControlArgs(
            action = null,
            brightness = 50,
            colorTempKelvin = null,
            color = null,
            userPrompt = "亮度设成50",
        )
        assertNull(adjustOnly.action)
        assertEquals(50, adjustOnly.brightness)
    }

    @Test
    fun allLightsQueryRespectsRoomScopeAndWholeHomePhrases() {
        assertFalse(LlmDeviceControlPolicy.isAllLightsQuery("灯", "打开灯", "on"))
        assertTrue(LlmDeviceControlPolicy.isAllLightsQuery("客厅主灯", "把灯都关了", "off"))
        assertTrue(LlmDeviceControlPolicy.isAllLightsQuery("所有灯", "关掉所有灯", "off"))
        assertFalse(LlmDeviceControlPolicy.isAllLightsQuery("客厅主灯", "把客厅主灯关了", "off"))
        assertFalse(LlmDeviceControlPolicy.isAllLightsQuery("卧室灯", "把卧室的灯都关了", "off"))
    }
}