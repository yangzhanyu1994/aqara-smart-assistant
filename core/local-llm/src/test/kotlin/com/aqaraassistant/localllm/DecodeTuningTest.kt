package com.aqaraassistant.localllm

import kotlin.test.*

class DecodeTuningTest {
    @Test fun respectsPoolAndRetainsDefaultsOnNoiseOrFailure() {
        assertTrue(DecodeTuning.candidates(0).isEmpty())
        assertEquals(listOf(4, 3), DecodeTuning.candidates(4))
        val samples = mapOf(6 to List(4) { 100L }, 4 to List(4) { 94L }, 3 to List(4) { 130L })
        assertEquals(6, DecodeTuning.choose(6, samples))
        assertEquals(6, DecodeTuning.choose(6, samples - 4))
        assertEquals(6, DecodeTuning.choose(6, samples + (4 to listOf(0L, 60L, 60L, 80L))))
        assertEquals(4, DecodeTuning.choose(6, samples + (4 to listOf(75L, 70L, 72L, 900L))))
    }
}
