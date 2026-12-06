package com.aqaraassistant.app.assist

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AssistVoiceLoopTest {
    @Test
    fun postSpeakIdleExitsOnlyWhenArmedAndNoSpeech() {
        val gate = AssistPostSpeakIdleGate()
        assertFalse(gate.shouldExitAfterMs(AssistVoiceLoopPolicy.POST_SPEAK_IDLE_EXIT_MS))
        gate.armForNextListen()
        assertFalse(gate.shouldExitAfterMs(2_999))
        assertTrue(gate.shouldExitAfterMs(3_000))
    }

    @Test
    fun validSpeechDisarmsIdleExit() {
        val gate = AssistPostSpeakIdleGate()
        gate.armForNextListen()
        gate.onValidSpeech()
        assertFalse(gate.shouldExitAfterMs(5_000))
    }

    @Test
    fun tailSilencePolicyIsSubSecondForVad() {
        assertTrue(AssistVoiceLoopPolicy.TAIL_SILENCE_MS in 600L..1_000L)
    }
}