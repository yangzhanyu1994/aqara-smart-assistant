package com.aqaraassistant.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VoiceTransportRetryPolicyTest {
    private val policy = VoiceTransportRetryPolicy(maxRetries = 2, initialBackoffMs = 500L)

    @Test
    fun retriesTransientAsrUntilLimit() {
        assertTrue(policy.shouldRetryAsr(DoubaoAsrFailure.TRANSPORT, 0))
        assertTrue(policy.shouldRetryAsr(DoubaoAsrFailure.TIMEOUT, 1))
        assertFalse(policy.shouldRetryAsr(DoubaoAsrFailure.TRANSPORT, 2))
        assertFalse(policy.shouldRetryAsr(DoubaoAsrFailure.MISSING_KEY, 0))
    }

    @Test
    fun retriesTransientTtsUntilLimit() {
        assertTrue(policy.shouldRetryTts(DoubaoTtsFailure.TRANSPORT, 0))
        assertTrue(policy.shouldRetryTts(DoubaoTtsFailure.SERVICE, 1))
        assertFalse(policy.shouldRetryTts(DoubaoTtsFailure.TIMEOUT, 2))
        assertFalse(policy.shouldRetryTts(DoubaoTtsFailure.INVALID_INPUT, 0))
    }

    @Test
    fun backoffDoubles() {
        assertEquals(500L, policy.backoffMs(0))
        assertEquals(1000L, policy.backoffMs(1))
        assertEquals(2000L, policy.backoffMs(2))
    }
}