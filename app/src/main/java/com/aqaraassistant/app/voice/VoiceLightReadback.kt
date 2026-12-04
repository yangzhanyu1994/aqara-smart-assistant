package com.aqaraassistant.app.voice

import com.aqaraassistant.voice.DeviceOutcome
import host.LocalExecutionAttempt
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import mcp.AqaraLightChange
import mcp.AqaraLightEndpoint
import mcp.AqaraLightPowerController
import mcp.AqaraLightReading
import mcp.AqaraPower

/**
 * Shared native route and device-free integration fixture, using the real one-write MCP controller.
 * The owning UI decides confirmation; the controller's independent readback decides the result.
 */
internal suspend fun runVoiceLightWithReadback(
    controller: AqaraLightPowerController,
    endpoint: AqaraLightEndpoint,
    desired: AqaraPower,
    current: () -> Boolean,
    confirm: suspend (AqaraPower) -> Boolean,
    revalidate: suspend () -> Boolean,
    record: (LocalExecutionAttempt) -> Unit,
): DeviceOutcome {
    var approved = false
    var attempt = LocalExecutionAttempt.PRE_DISPATCH
    try {
        coroutineContext.ensureActive()
        if (!current()) return DeviceOutcome.REJECTED
        val reading = controller.read(endpoint) as? AqaraLightReading.Ready ?: return DeviceOutcome.REJECTED
        coroutineContext.ensureActive()
        if (reading.power == desired || !current()) return DeviceOutcome.REJECTED
        approved = confirm(reading.power)
        coroutineContext.ensureActive()
        if (!approved || !current() || !revalidate() || !current()) return DeviceOutcome.REJECTED
        coroutineContext.ensureActive()
        attempt = LocalExecutionAttempt.DELIVERY_UNKNOWN
        return when (val result = controller.setPower(endpoint, reading.power, desired)) {
            is AqaraLightChange.Verified -> if (result.power == desired) {
                attempt = LocalExecutionAttempt.READBACK_VERIFIED
                DeviceOutcome.CONFIRMED
            } else DeviceOutcome.UNKNOWN
            is AqaraLightChange.NotSent -> {
                attempt = LocalExecutionAttempt.PROVIDER_CONFIRMED_NOT_SENT
                DeviceOutcome.REJECTED
            }
            is AqaraLightChange.NotVerified -> DeviceOutcome.UNKNOWN
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        coroutineContext.ensureActive()
        return if (attempt == LocalExecutionAttempt.PRE_DISPATCH) DeviceOutcome.REJECTED else DeviceOutcome.UNKNOWN
    } finally {
        if (approved) record(attempt)
    }
}
