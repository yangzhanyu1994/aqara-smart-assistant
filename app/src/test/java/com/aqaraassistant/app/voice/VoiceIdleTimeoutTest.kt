package com.aqaraassistant.app.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceIdleTimeoutTest {

    @Test
    fun expiresAfterTimeoutWhenListening() {
        val t = VoiceIdleTimeout(5_000L)
        t.arm(0L)
        assertFalse(t.isExpired(4_999L))
        assertTrue(t.isExpired(5_000L))
    }

    @Test
    fun pausedDuringPlaybackDoesNotExpire() {
        val t = VoiceIdleTimeout(5_000L)
        t.arm(0L)
        t.pause()
        assertFalse(t.isExpired(60_000L))
        t.resumeListening(60_000L)
        assertFalse(t.isExpired(64_999L))
        assertTrue(t.isExpired(65_000L))
    }

    @Test
    fun validSpeechResetsDeadline() {
        val t = VoiceIdleTimeout(5_000L)
        t.arm(0L)
        t.onValidSpeech(4_000L)
        assertFalse(t.isExpired(8_999L))
        assertTrue(t.isExpired(9_000L))
    }
}