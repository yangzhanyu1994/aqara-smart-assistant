package com.aqaraassistant.app.voice

import kotlin.test.Test
import kotlin.test.assertEquals

class VoiceStartDecisionTest {
    @Test fun onlyFullyAuthorizedIdleForegroundCanOpenVoice() {
        val flags = listOf(false, true)
        for (confirmed in flags) for (foreground in flags) for (permission in flags)
            for (configured in flags) for (busy in flags) {
                val decision = decideVoiceStart(confirmed, foreground, permission, configured, busy)
                val allowed = decision == VoiceStartDecision.Ready
                assertEquals(confirmed && foreground && permission && configured && !busy, allowed)
            }
    }

    @Test fun grantingAndroidPermissionDoesNotReplacePerTurnConsent() {
        assertEquals(
            VoiceStartDecision.Unconfirmed,
            decideVoiceStart(confirmed = false, foreground = true, micPermission = true, keyConfiguration = true, busy = false),
        )
    }

    @Test fun configurationOrPermissionCanBeLostBeforeStartingAfterPreflight() {
        assertEquals(VoiceStartDecision.ConfigurationMissing, decideVoiceStart(true, true, true, false, false))
        assertEquals(VoiceStartDecision.PermissionMissing, decideVoiceStart(true, true, false, true, false))
        assertEquals(VoiceStartDecision.Background, decideVoiceStart(true, false, true, true, false))
    }
}
