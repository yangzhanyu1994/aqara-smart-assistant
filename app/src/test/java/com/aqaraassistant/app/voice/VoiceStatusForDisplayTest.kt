package com.aqaraassistant.app.voice

import com.aqaraassistant.voice.DeviceOutcome
import com.aqaraassistant.voice.VoiceState
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VoiceStatusForDisplayTest {
    @Test fun distinguishesFailureStagesWithoutPrivateDetails() {
        val phases = VoiceState.Phase.entries
        val output = phases.map { voiceStatusForDisplay(VoiceState.Failed(783621, it, null), false) }
        assertTrue(output.toSet().size == phases.size)
        assertContains(output[0], "识别")
        assertContains(output[1], "处理")
        assertContains(output[2], "播报")
        assertTrue(output.none { "783621" in it })
        assertFalse("secret-text" in voiceStatusForDisplay(VoiceState.Listening(783621, "secret-text"), false))
    }

    @Test fun playbackFailureDoesNotRewriteVerifiedOrUnknownDeviceReadback() {
        val verified = VoiceState.Failed(1, VoiceState.Phase.PLAYBACK, DeviceOutcome.CONFIRMED)
        val unknown = verified.copy(outcome = DeviceOutcome.UNKNOWN)
        assertContains(voiceStatusForDisplay(verified, true), "设备状态已独立核实")
        assertContains(voiceStatusForDisplay(unknown, true), "设备结果未核实")
        assertFalse("已独立核实" in voiceStatusForDisplay(unknown, true))
        assertContains(voiceStatusForDisplay(VoiceState.Interrupted(1), true), "不会撤销")
    }
}
