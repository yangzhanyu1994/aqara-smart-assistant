package com.aqaraassistant.app.voice

import com.aqaraassistant.voice.DoubaoAsrFailure
import com.aqaraassistant.voice.DoubaoTtsFailure
import com.aqaraassistant.voice.VoiceResolutionFailure
import com.aqaraassistant.voice.VoiceState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VoiceCallFailureClassifierTest {
    @Test
    fun transportShowsReconnectNotGenericConnectionForLlm() {
        val failed = VoiceState.Failed(
            id = 1,
            phase = VoiceState.Phase.RESOLUTION,
            outcome = null,
            resolutionFailure = VoiceResolutionFailure.LLM_ERROR,
        )
        val p = classifyFailed(failed)
        assertEquals(VoiceCallFailureKind.LLM, p.kind)
        assertEquals("模型回复失败", p.statusLine)
        assertFalse(p.showReconnectChip)
    }

    @Test
    fun asrTransportUsesNetworkDisconnect() {
        val failed = VoiceState.Failed(1, VoiceState.Phase.RECOGNITION, null, asrFailure = DoubaoAsrFailure.TRANSPORT)
        val p = classifyFailed(failed)
        assertEquals("网络断开", p.statusLine)
        assertTrue(p.showReconnectChip)
    }

    @Test
    fun noSpeechAutoContinues() {
        val p = voiceCallPresentation(VoiceState.NoSpeech(1))
        assertEquals(VoiceCallFailureKind.NO_SPEECH, p.kind)
        assertTrue(p.autoContinueCall)
        assertFalse(p.useErrorOrb)
    }

    @Test
    fun ttsAuthIsDistinctFromTransport() {
        val failed = VoiceState.Failed(
            1,
            VoiceState.Phase.PLAYBACK,
            null,
            synthesisFailure = DoubaoTtsFailure.MISSING_CREDENTIALS,
        )
        val p = classifyFailed(failed)
        assertEquals("语音服务鉴权失败", p.statusLine)
        assertEquals(VoiceCallFailureKind.AUTH, p.kind)
    }
}