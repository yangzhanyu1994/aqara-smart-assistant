package com.aqaraassistant.voice

import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HoldToTalkAsrPolicyTest {
    @Test
    fun recordedSpeechIsForwardedInFullButOmniRequiresExplicitSelection() {
        val pcm = tone(durationMs = 500, amplitude = 6000)
        val forwarded = HoldToTalkAsrPolicy.forwardPcm(pcm)

        assertTrue(pcm.isNotEmpty())
        assertEquals(pcm.size, forwarded.forwardedBytes)
        assertEquals(pcm.size, forwarded.chunks.sumOf { it.size })
        assertTrue(forwarded.chunks.isNotEmpty())
        assertEquals(pcm.toList(), forwarded.chunks.fold(ByteArray(0)) { acc, chunk -> acc + chunk }.toList())
        assertTrue(forwarded.stats.hasSpeechEnergy)
        assertFalse(forwarded.stats.isSilent)
        assertTrue(forwarded.stats.rms > 0.05)
        assertTrue(forwarded.stats.durationMs in 480..520)

        val plan = HoldToTalkAsrPolicy.plan(
            selected = HoldToTalkEngine.MODELBEST_OMNI,
            loadedModel = miniCpmV(),
            systemAvailable = true,
            doubaoReady = false,
        )
        assertEquals(HoldToTalkEngine.MODELBEST_OMNI, plan.engine)
        assertEquals(null, plan.reroutedFrom)
        assertFalse(HoldToTalkAsrPolicy.canStart(plan, systemAvailable = true, doubaoReady = true))
        assertTrue(plan.reasonCode.contains("minicpm_v"))
        assertTrue(plan.reasonCode.contains("no_audio_encoder"))
        val status = plan.statusLine.orEmpty()
        assertTrue(status.contains("手动选择豆包"))
        assertTrue(status.contains("手机系统识别"))
        assertFalse(status.contains("靠近麦克风"))

        val capture = HoldToTalkCapture(pcm = forwarded.stats, holdDurationMs = forwarded.stats.durationMs.toLong())
        val empty = HoldToTalkAsrPolicy.explainEmpty(plan, capture)
        assertTrue(empty.contains("已录到语音"))
        assertTrue(empty.contains("未返回文字"))
        assertFalse(empty.contains("靠近麦克风"))

        val log = HoldToTalkAsrPolicy.logLine(plan, capture, outcome = "empty", transcriptChars = 0)
        assertTrue(log.contains("model_returned_empty"))
        assertTrue(log.contains("bytes=${pcm.size}"))
        assertTrue(log.contains("audio_nonzero"))
        assertTrue(log.contains("engine=modelbest_omni"))
        assertTrue(log.contains("explicit_selection_required"))
        assertFalse(log.contains("Bearer"))
    }

    @Test
    fun silenceAndShortBuffersAreNotDescribedAsUnclearSpeech() {
        val silent = ByteArray(16_000 * 2)
        val silentForwarded = HoldToTalkAsrPolicy.forwardPcm(silent)
        assertEquals(silent.size, silentForwarded.forwardedBytes)
        assertTrue(silentForwarded.stats.isSilent)
        val silentMessage = HoldToTalkAsrPolicy.explainEmpty(
            plan = HoldToTalkAsrPolicy.plan(
                selected = HoldToTalkEngine.MODELBEST_OMNI,
                loadedModel = miniCpmV(),
                systemAvailable = true,
                doubaoReady = true,
            ),
            capture = HoldToTalkCapture(pcm = silentForwarded.stats),
        )
        assertTrue(silentMessage.contains("能量过低"))
        assertTrue(silentMessage.contains("靠近麦克风"))

        val blip = tone(durationMs = 80, amplitude = 8000)
        val blipMessage = HoldToTalkAsrPolicy.explainEmpty(
            plan = HoldToTalkPlan(HoldToTalkEngine.SYSTEM, null, null, "system_recognizer"),
            capture = HoldToTalkCapture(pcm = Pcm16Capture.analyze(blip)),
        )
        assertTrue(blipMessage.contains("按住时间太短"))
        assertFalse(blipMessage.contains("靠近麦克风"))
    }

    @Test
    fun oneSecondChunksKeepTheTailAndCloudFallbackRequiresSelection() {
        val pcm = ByteArray(40_000) { index -> (index % 97).toByte() }
        val forwarded = HoldToTalkAsrPolicy.forwardPcm(pcm, chunkBytes = 32_000)
        assertEquals(listOf(32_000, 8_000), forwarded.chunks.map { it.size })
        assertEquals(40_000, forwarded.forwardedBytes)

        val plan = HoldToTalkAsrPolicy.plan(
            selected = HoldToTalkEngine.MODELBEST_OMNI,
            loadedModel = miniCpmV(),
            systemAvailable = false,
            doubaoReady = true,
        )
        assertEquals(HoldToTalkEngine.MODELBEST_OMNI, plan.engine)
        assertEquals(null, plan.reroutedFrom)
        assertFalse(HoldToTalkAsrPolicy.canStart(plan, systemAvailable = false, doubaoReady = true))
        assertTrue(plan.statusLine.orEmpty().contains("豆包"))

        val stuck = HoldToTalkAsrPolicy.plan(
            selected = HoldToTalkEngine.MODELBEST_OMNI,
            loadedModel = miniCpmV(),
            systemAvailable = false,
            doubaoReady = false,
        )
        assertEquals(HoldToTalkEngine.MODELBEST_OMNI, stuck.engine)
        assertTrue(stuck.reasonCode.contains("explicit_selection_required"))
        assertFalse(stuck.statusLine.orEmpty().contains("靠近麦克风"))
    }

    @Test
    fun emptyPcmProducesNoChunksAndSecretsStayOutOfTheLog() {
        val forwarded = HoldToTalkAsrPolicy.forwardPcm(ByteArray(0))
        assertTrue(forwarded.chunks.isEmpty())
        assertEquals(0, forwarded.forwardedBytes)
        val log = HoldToTalkAsrPolicy.logLine(
            plan = HoldToTalkPlan(HoldToTalkEngine.SYSTEM, null, null, "system_recognizer"),
            capture = HoldToTalkCapture(recognizerPeakRms = 7.5f, holdDurationMs = 900),
            outcome = "error",
            transcriptChars = 0,
            detail = "Authorization: Bearer secret-token",
        )
        assertTrue(log.contains("detail=redacted"))
        assertFalse(log.contains("secret-token"))
        assertTrue(HoldToTalkAsrPolicy.recognizerRmsIndicatesSpeech(7.5f))
        assertFalse(HoldToTalkAsrPolicy.recognizerRmsIndicatesSpeech(0.2f))
    }

    @Test
    fun arbitraryProviderErrorsCannotLeakPrivateText() {
        val log = HoldToTalkAsrPolicy.logLine(
            plan = HoldToTalkPlan(HoldToTalkEngine.SYSTEM, null, null, "system_recognizer"),
            capture = HoldToTalkCapture(holdDurationMs = 900),
            outcome = "error",
            transcriptChars = 0,
            detail = "客厅设备编号1234 用户口令abcdef http://private.local",
        )
        assertTrue(log.contains("detail=redacted"))
        assertFalse(log.contains("客厅"))
        assertFalse(log.contains("abcdef"))
        assertFalse(log.contains("private.local"))
    }

    @Test
    fun selectedSystemDoesNotUploadToConfiguredCloudAndViceVersa() {
        val system = HoldToTalkAsrPolicy.plan(HoldToTalkEngine.SYSTEM, null, false, true)
        assertEquals(HoldToTalkEngine.SYSTEM, system.engine)
        assertFalse(HoldToTalkAsrPolicy.canStart(system, false, true))
        val doubao = HoldToTalkAsrPolicy.plan(HoldToTalkEngine.DOUBAO, null, true, false)
        assertEquals(HoldToTalkEngine.DOUBAO, doubao.engine)
        assertFalse(HoldToTalkAsrPolicy.canStart(doubao, true, false))
        assertTrue(HoldToTalkAsrPolicy.canStart(doubao, false, true))
    }

    private fun miniCpmV() = LoadedTextModel(
        displayName = "MiniCPM-V-4.7-1B (Q4_K_M)",
        family = "MiniCPM-V",
        supportsAudio = false,
    )

    private fun tone(durationMs: Int, amplitude: Int, freqHz: Int = 440): ByteArray {
        val samples = ModelBestAudioCodec.INPUT_SAMPLE_RATE_HZ * durationMs / 1000
        val out = ByteArray(samples * 2)
        for (index in 0 until samples) {
            val t = index.toDouble() / ModelBestAudioCodec.INPUT_SAMPLE_RATE_HZ
            val sample = (sin(2.0 * PI * freqHz * t) * amplitude).toInt().coerceIn(-32767, 32767)
            out[index * 2] = (sample and 0xFF).toByte()
            out[index * 2 + 1] = ((sample ushr 8) and 0xFF).toByte()
        }
        return out
    }
}
