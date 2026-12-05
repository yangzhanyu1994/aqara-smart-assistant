package com.aqaraassistant.app.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import mcp.AqaraDeviceStatus
import mcp.AqaraPower

class DevicePowerStateMergeTest {

    @Test
    fun optimisticOffDimsCardImmediately() {
        val lit = AqaraDeviceStatus(
            power = AqaraPower.ON,
            brightnessPercent = 80,
            colorTempKelvin = 4000,
            summary = "已开启 · 80% · 4000K",
        )
        val off = DevicePowerStateMerge.optimisticStatus(lit, AqaraPower.OFF)
        assertEquals(AqaraPower.OFF, off.power)
        assertEquals(null, off.brightnessPercent)
        assertEquals("已关闭", off.summary)
    }

    @Test
    fun optimisticOnBrightensCard() {
        val dark = AqaraDeviceStatus(power = AqaraPower.OFF, summary = "已关闭")
        val on = DevicePowerStateMerge.optimisticStatus(dark, AqaraPower.ON)
        assertEquals(AqaraPower.ON, on.power)
        assertTrue(on.summary.contains("已开启"))
    }

    @Test
    fun onOffOnSequenceKeepsUiAlignedWithCommands() {
        var ui: AqaraDeviceStatus? = AqaraDeviceStatus(power = AqaraPower.OFF, summary = "已关闭")
        ui = DevicePowerStateMerge.optimisticStatus(ui, AqaraPower.ON)
        assertEquals(AqaraPower.ON, ui.power)
        ui = DevicePowerStateMerge.mergeAfterCommand(
            ui,
            AqaraDeviceStatus(power = AqaraPower.ON, brightnessPercent = 60, summary = "已开启 · 60%"),
            AqaraPower.ON,
        )
        assertEquals(AqaraPower.ON, ui.power)
        ui = DevicePowerStateMerge.optimisticStatus(ui, AqaraPower.OFF)
        assertEquals(AqaraPower.OFF, ui.power)
        val staleRead = AqaraDeviceStatus(
            power = AqaraPower.ON,
            brightnessPercent = 60,
            summary = "已开启 · 60%",
        )
        ui = DevicePowerStateMerge.mergeAfterCommand(ui, staleRead, AqaraPower.OFF)
        assertEquals(AqaraPower.OFF, ui.power)
        assertFalse(ui.summary.contains("60%"))
        ui = DevicePowerStateMerge.optimisticStatus(ui, AqaraPower.ON)
        ui = DevicePowerStateMerge.mergeAfterCommand(
            ui,
            AqaraDeviceStatus(power = AqaraPower.ON, summary = "已开启"),
            AqaraPower.ON,
        )
        assertEquals(AqaraPower.ON, ui.power)
    }
}