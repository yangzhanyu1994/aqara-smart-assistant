package com.aqaraassistant.app.aqaramcp

import kotlin.test.Test
import kotlin.test.assertFalse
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
}