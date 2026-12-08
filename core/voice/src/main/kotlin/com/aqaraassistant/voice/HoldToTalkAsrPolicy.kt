package com.aqaraassistant.voice

import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 按下说话实际交给哪个识别器。
 *
 * 面壁 MiniCPM-o Realtime 是全双工对话模型：服务端按约 1 秒一步推理，前几步会被强制 listen，
 * `kind=listen` 不带用户原文。它不是语音转文字接口。
 */
enum class HoldToTalkEngine {
    MODELBEST_OMNI,
    DOUBAO,
    SYSTEM,
}

/**
 * 当前加载的端侧文本/视觉模型。本应用的 llama.cpp 运行时没有音频编码器，
 * 也不会加载 mmproj / audio projector。MiniCPM-V 不能把麦克风音频转成文字。
 */
data class LoadedTextModel(
    val displayName: String?,
    val family: String?,
    val supportsAudio: Boolean,
)

data class HoldToTalkPlan(
    val engine: HoldToTalkEngine,
    val reroutedFrom: HoldToTalkEngine?,
    /** 标题下的诚实状态。未改道且引擎可用时为 null。 */
    val statusLine: String?,
    /** 操作日志原因码。不含密钥、不含用户原文。 */
    val reasonCode: String,
)

data class Pcm16Stats(
    val pcmBytes: Int,
    val sampleRateHz: Int,
    val durationMs: Int,
    val rms: Double,
    val peakAbs: Int,
) {
    val hasSpeechEnergy: Boolean
        get() = durationMs >= SPEECH_MIN_MS && (rms >= SPEECH_RMS || peakAbs >= SPEECH_PEAK)

    val isSilent: Boolean
        get() = pcmBytes < 2 || (rms < SILENCE_RMS && peakAbs < SILENCE_PEAK)

    companion object {
        const val SPEECH_MIN_MS = 280
        const val SPEECH_RMS = 0.012
        const val SPEECH_PEAK = 800
        const val SILENCE_RMS = 0.004
        const val SILENCE_PEAK = 200
    }
}

data class HoldToTalkCapture(
    val pcm: Pcm16Stats? = null,
    val holdDurationMs: Long = 0L,
    /** Android SpeechRecognizer.onRmsChanged 的峰值。未知时为 null。 */
    val recognizerPeakRms: Float? = null,
) {
    fun durationMs(): Long = when {
        pcm != null && pcm.durationMs > 0 -> pcm.durationMs.toLong()
        else -> holdDurationMs
    }

    fun heardSpeech(): Boolean {
        if (pcm?.hasSpeechEnergy == true) return true
        return HoldToTalkAsrPolicy.recognizerRmsIndicatesSpeech(recognizerPeakRms)
    }

    fun levelKnown(): Boolean {
        if (pcm != null && pcm.pcmBytes > 0) return true
        val peak = recognizerPeakRms
        return peak != null && peak.isFinite()
    }
}

data class ForwardedPcm(
    val stats: Pcm16Stats,
    val chunks: List<ByteArray>,
) {
    val forwardedBytes: Int get() = chunks.sumOf { it.size }
}

object Pcm16Capture {
    fun analyze(pcm16Le: ByteArray, sampleRateHz: Int = ModelBestAudioCodec.INPUT_SAMPLE_RATE_HZ): Pcm16Stats {
        val even = pcm16Le.size - (pcm16Le.size % 2)
        val samples = even / 2
        var sumSq = 0.0
        var peak = 0
        var index = 0
        while (index + 1 < even) {
            val lo = pcm16Le[index].toInt() and 0xFF
            val hi = pcm16Le[index + 1].toInt()
            val sample = ((hi shl 8) or lo).toShort().toInt()
            val magnitude = if (sample == Short.MIN_VALUE.toInt()) 32768 else abs(sample)
            if (magnitude > peak) peak = magnitude
            val value = sample.toDouble()
            sumSq += value * value
            index += 2
        }
        val rms = if (samples == 0) 0.0 else sqrt(sumSq / samples) / 32768.0
        val durationMs = if (sampleRateHz <= 0 || samples == 0) 0 else ((samples * 1000L) / sampleRateHz).toInt()
        return Pcm16Stats(
            pcmBytes = even,
            sampleRateHz = sampleRateHz,
            durationMs = durationMs,
            rms = rms,
            peakAbs = peak,
        )
    }

    /**
     * 切成不超过 [chunkBytes] 的单声道 PCM16。不足一块的尾部保留，不丢非空录音。
     * 只丢掉末尾无法组成一个采样的单个字节。
     */
    fun chunk(pcm16Le: ByteArray, chunkBytes: Int = ModelBestAudioCodec.INPUT_SAMPLE_RATE_HZ * 2): List<ByteArray> {
        val even = pcm16Le.size - (pcm16Le.size % 2)
        if (even <= 0) return emptyList()
        val evenChunk = (chunkBytes / 2).coerceAtLeast(1) * 2
        val out = ArrayList<ByteArray>((even + evenChunk - 1) / evenChunk)
        var offset = 0
        while (offset < even) {
            val end = minOf(even, offset + evenChunk)
            out.add(pcm16Le.copyOfRange(offset, end))
            offset = end
        }
        return out
    }

    class Meter(private val sampleRateHz: Int = ModelBestAudioCodec.INPUT_SAMPLE_RATE_HZ) {
        private val buffer = java.io.ByteArrayOutputStream()

        fun accept(pcm16Le: ByteArray) {
            if (pcm16Le.isNotEmpty()) buffer.write(pcm16Le)
        }

        fun snapshot(): Pcm16Stats = analyze(buffer.toByteArray(), sampleRateHz)
    }
}

object HoldToTalkAsrPolicy {
    fun plan(
        selected: HoldToTalkEngine,
        loadedModel: LoadedTextModel?,
        systemAvailable: Boolean,
        doubaoReady: Boolean,
    ): HoldToTalkPlan = when (selected) {
        HoldToTalkEngine.MODELBEST_OMNI -> routeOmni(loadedModel, systemAvailable, doubaoReady)
        HoldToTalkEngine.SYSTEM -> if (systemAvailable) {
            HoldToTalkPlan(HoldToTalkEngine.SYSTEM, null, null, "system_recognizer")
        } else if (doubaoReady) {
            HoldToTalkPlan(
                engine = HoldToTalkEngine.DOUBAO,
                reroutedFrom = HoldToTalkEngine.SYSTEM,
                statusLine = "手机系统语音识别不可用，已改用豆包识别",
                reasonCode = "system_unavailable_fallback_doubao",
            )
        } else {
            HoldToTalkPlan(
                engine = HoldToTalkEngine.SYSTEM,
                reroutedFrom = null,
                statusLine = "当前手机没有可用的系统语音识别服务",
                reasonCode = "system_unavailable",
            )
        }
        HoldToTalkEngine.DOUBAO -> if (doubaoReady) {
            HoldToTalkPlan(HoldToTalkEngine.DOUBAO, null, null, "doubao")
        } else if (systemAvailable) {
            HoldToTalkPlan(
                engine = HoldToTalkEngine.SYSTEM,
                reroutedFrom = HoldToTalkEngine.DOUBAO,
                statusLine = "豆包识别未配置，已改用手机系统识别",
                reasonCode = "doubao_unready_fallback_system",
            )
        } else {
            HoldToTalkPlan(
                engine = HoldToTalkEngine.DOUBAO,
                reroutedFrom = null,
                statusLine = "请先配置豆包语音识别，或切换手机系统识别",
                reasonCode = "doubao_unready",
            )
        }
    }

    /**
     * 把一段已经录好的 PCM16 送进分片器。非空缓冲区必须原样覆盖到分片里，再决定是否改道。
     */
    fun forwardPcm(
        pcm16Le: ByteArray,
        chunkBytes: Int = ModelBestAudioCodec.INPUT_SAMPLE_RATE_HZ * 2,
    ): ForwardedPcm {
        val chunks = Pcm16Capture.chunk(pcm16Le, chunkBytes)
        return ForwardedPcm(stats = Pcm16Capture.analyze(pcm16Le), chunks = chunks)
    }

    fun explainEmpty(plan: HoldToTalkPlan, capture: HoldToTalkCapture): String {
        val duration = capture.durationMs()
        if (duration in 1 until Pcm16Stats.SPEECH_MIN_MS && !capture.heardSpeech()) {
            return "按住时间太短（${duration}ms），请按住说话后再松开"
        }
        if (capture.levelKnown() && !capture.heardSpeech()) {
            return "麦克风能量过低（${duration}ms，${formatLevel(capture)}），请靠近麦克风重试"
        }
        val who = when (plan.engine) {
            HoldToTalkEngine.SYSTEM -> "手机系统识别"
            HoldToTalkEngine.DOUBAO -> "豆包识别"
            HoldToTalkEngine.MODELBEST_OMNI -> "面壁 MiniCPM-o"
        }
        val level = if (capture.levelKnown()) "${duration}ms，${formatLevel(capture)}" else "音量未知"
        return "已录到语音（$level），${who}未返回文字。${engineLimitation(plan)}"
    }

    fun recognizerTimeoutMessage(peakRms: Float?): String =
        if (recognizerRmsIndicatesSpeech(peakRms)) {
            "系统语音识别超时（已检测到声音，${formatPeak(peakRms)}），请再试一次"
        } else if (peakRms != null && peakRms.isFinite()) {
            "系统语音识别超时，麦克风能量过低，请靠近麦克风重试"
        } else {
            "系统语音识别超时，未得到文字"
        }

    fun recognizerRmsIndicatesSpeech(peak: Float?): Boolean {
        if (peak == null || !peak.isFinite()) return false
        // AOSP 的 onRmsChanged 大约是 0..10；部分机型回报负的 dBFS。
        return if (peak < 0f) peak >= -45f else peak >= 2f
    }

    fun logLine(
        plan: HoldToTalkPlan,
        capture: HoldToTalkCapture,
        outcome: String,
        transcriptChars: Int,
        detail: String? = null,
    ): String {
        val pcm = capture.pcm
        val rms = pcm?.let { formatFixed(it.rms) } ?: "-"
        val peak = capture.recognizerPeakRms?.takeIf { it.isFinite() }?.let { formatFixed(it.toDouble()) } ?: "-"
        val safeDetail = sanitizeDetail(detail)
        val line = buildString {
            append("ptt result=").append(outcome)
            append(" engine=").append(plan.engine.name.lowercase())
            plan.reroutedFrom?.let { append(" from=").append(it.name.lowercase()) }
            append(" bytes=").append(pcm?.pcmBytes ?: 0)
            append(" durMs=").append(capture.durationMs())
            append(" rms=").append(rms)
            append(" peakRms=").append(peak)
            append(" chars=").append(transcriptChars.coerceAtLeast(0))
            append(" reason=").append(plan.reasonCode)
            if (outcome != "ok" && capture.heardSpeech()) append(";model_returned_empty")
            if (pcm != null && pcm.pcmBytes > 0 && pcm.isSilent) append(";audio_silent")
            if (pcm != null && pcm.pcmBytes > 0 && !pcm.isSilent) append(";audio_nonzero")
            if (safeDetail.isNotEmpty()) append(" detail=").append(safeDetail)
        }
        return line.take(240)
    }

    private fun routeOmni(
        loadedModel: LoadedTextModel?,
        systemAvailable: Boolean,
        doubaoReady: Boolean,
    ): HoldToTalkPlan {
        val localNote = localAudioNote(loadedModel)
        val reason = buildString {
            append("modelbest_omni_no_user_transcript")
            if (loadedModel != null && !loadedModel.supportsAudio) append(";local_gguf_no_audio_encoder")
            if (loadedModel?.family?.contains("MiniCPM-V", ignoreCase = true) == true) append(";minicpm_v")
        }
        return when {
            systemAvailable -> HoldToTalkPlan(
                engine = HoldToTalkEngine.SYSTEM,
                reroutedFrom = HoldToTalkEngine.MODELBEST_OMNI,
                statusLine = "面壁 MiniCPM-o 不返回转写（$localNote），已改用手机系统识别",
                reasonCode = reason,
            )
            doubaoReady -> HoldToTalkPlan(
                engine = HoldToTalkEngine.DOUBAO,
                reroutedFrom = HoldToTalkEngine.MODELBEST_OMNI,
                statusLine = "面壁 MiniCPM-o 不返回转写（$localNote），已改用豆包识别",
                reasonCode = reason,
            )
            else -> HoldToTalkPlan(
                engine = HoldToTalkEngine.MODELBEST_OMNI,
                reroutedFrom = null,
                statusLine = "面壁 MiniCPM-o 只回对话、不转写；$localNote。本机无系统识别，也未配置豆包",
                reasonCode = "$reason;no_fallback",
            )
        }
    }

    private fun localAudioNote(loadedModel: LoadedTextModel?): String {
        if (loadedModel != null && !loadedModel.supportsAudio) {
            val name = loadedModel.displayName?.takeIf { it.isNotBlank() }
                ?: loadedModel.family?.takeIf { it.isNotBlank() }
                ?: "端侧模型"
            return "端侧 $name 无音频编码器"
        }
        return "端侧模型不接收这段麦克风音频"
    }

    private fun engineLimitation(plan: HoldToTalkPlan): String {
        val mentionsOmni = plan.engine == HoldToTalkEngine.MODELBEST_OMNI ||
            plan.reroutedFrom == HoldToTalkEngine.MODELBEST_OMNI ||
            plan.reasonCode.contains("minicpm_v") ||
            plan.reasonCode.contains("no_audio_encoder")
        return if (mentionsOmni) {
            "面壁接口只返回对话、不返回你说的原话；端侧 MiniCPM-V 没有音频编码器。"
        } else {
            ""
        }
    }

    private fun formatLevel(capture: HoldToTalkCapture): String {
        val pcm = capture.pcm
        if (pcm != null && pcm.pcmBytes > 0) {
            return "${pcm.pcmBytes}字节，RMS ${formatFixed(pcm.rms)}"
        }
        return formatPeak(capture.recognizerPeakRms)
    }

    private fun formatPeak(peak: Float?): String =
        if (peak != null && peak.isFinite()) "系统RMS ${formatFixed(peak.toDouble())}" else "RMS未知"

    private fun formatFixed(value: Double): String = String.format(Locale.US, "%.4f", value)

    private fun sanitizeDetail(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val lower = raw.lowercase(Locale.US)
        if ("bearer" in lower || "api key" in lower || "apikey" in lower || "authorization" in lower) {
            return "redacted"
        }
        if (TOKEN_LIKE.containsMatchIn(raw)) return "redacted"
        val kept = raw.filter { ch ->
            ch.isLetterOrDigit() || ch in '\u4e00'..'\u9fff' || ch in " ._:-"
        }
        return kept.trim().take(60)
    }

    private val TOKEN_LIKE = Regex("[A-Za-z0-9_\\-]{24,}")
}
