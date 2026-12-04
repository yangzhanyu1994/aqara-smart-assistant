package com.aqaraassistant.app.voice

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VoiceLightConsentTest {
    @Test fun rejectedReviewCannotBeReopened() = runTest {
        val review = VoiceLightConsent()
        assertTrue(review.respond(false))
        assertFalse(review.respond(true))
        assertFalse(review.awaitApproval())
    }

    @Test fun approvalOfOneReviewDoesNotCarryToAnother() = runTest {
        val current = VoiceLightConsent()
        assertTrue(current.respond(true))
        assertTrue(current.awaitApproval())
        assertFalse(current.respond(false))
        val next = VoiceLightConsent()
        assertTrue(next.respond(false))
        assertFalse(next.awaitApproval())
    }
}
