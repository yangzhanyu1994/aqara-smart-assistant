package com.aqaraassistant.app.home

import mcp.AqaraDeviceStatus
import mcp.AqaraPower

/**
 * Home card power UI: optimistic toggles for on/off, merge readbacks without stale cloud lag regressing the card.
 */
object DevicePowerStateMerge {

    fun optimisticStatus(current: AqaraDeviceStatus?, desired: AqaraPower): AqaraDeviceStatus {
        val base = current ?: AqaraDeviceStatus(summary = if (desired == AqaraPower.ON) "已开启" else "已关闭")
        val summary = if (desired == AqaraPower.ON) {
            val parts = buildList {
                add("已开启")
                base.brightnessPercent?.let { add("$it%") }
                base.colorTempKelvin?.let { add("${it}K") }
            }
            parts.joinToString(" · ")
        } else {
            "已关闭"
        }
        return base.copy(
            power = desired,
            brightnessPercent = if (desired == AqaraPower.OFF) null else base.brightnessPercent,
            colorTempKelvin = if (desired == AqaraPower.OFF) null else base.colorTempKelvin,
            summary = summary,
        )
    }

    /**
     * After a verified or assumed write targeting [pendingDesired], keep optimistic power until readback agrees.
     */
    fun mergeAfterCommand(
        displayed: AqaraDeviceStatus?,
        readback: AqaraDeviceStatus,
        pendingDesired: AqaraPower?,
    ): AqaraDeviceStatus {
        if (pendingDesired == null) return readback
        val readPower = readback.power
        return when {
            readPower == pendingDesired -> readback
            readPower == null -> optimisticStatus(readback, pendingDesired)
            readPower != pendingDesired -> optimisticStatus(
                readback.copy(
                    brightnessPercent = displayed?.brightnessPercent ?: readback.brightnessPercent,
                    colorTempKelvin = displayed?.colorTempKelvin ?: readback.colorTempKelvin,
                ),
                pendingDesired,
            )
            else -> readback
        }
    }

    fun mergeBackgroundPoll(
        displayed: AqaraDeviceStatus?,
        readback: AqaraDeviceStatus,
        pendingDesired: AqaraPower?,
        pendingActive: Boolean,
    ): AqaraDeviceStatus {
        if (!pendingActive || pendingDesired == null) return readback
        return mergeAfterCommand(displayed, readback, pendingDesired)
    }
}