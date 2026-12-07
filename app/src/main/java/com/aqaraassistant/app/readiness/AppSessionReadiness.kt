package com.aqaraassistant.app.readiness

import android.content.Context
import com.aqaraassistant.app.R
import com.aqaraassistant.app.model.TextModelProfile
import com.aqaraassistant.app.settings.V3CredentialStatus

enum class ReadinessGap {
    MICROPHONE,
    TEXT_MODEL,
    VOICE_STT,
    VOICE_TTS,
}

data class AppReadinessInput(
    val microphoneGranted: Boolean,
    val voiceStt: V3CredentialStatus,
    val voiceTts: V3CredentialStatus,
    val activeTextModelStatus: V3CredentialStatus,
    val hasActiveTextModel: Boolean,
    val isLocalModelActiveAndLoaded: Boolean = false,
)

data class AppReadinessResult(
    val ready: Boolean,
    val gaps: List<ReadinessGap>,
) {
    fun userMessageZh(): String {
        if (gaps.isEmpty()) return ""
        val labels = gaps.map { gap ->
            when (gap) {
                ReadinessGap.MICROPHONE -> "麦克风权限"
                ReadinessGap.TEXT_MODEL -> "自定义工作模型"
                ReadinessGap.VOICE_STT -> "语音识别（豆包或系统端侧 STT）"
                ReadinessGap.VOICE_TTS -> "语音合成（豆包或面壁 TTS）"
            }
        }
        return "请先在「我的」完成：${labels.joinToString("、")}"
    }

    fun userMessage(context: Context): String {
        if (gaps.isEmpty()) return ""
        val labels = gaps.map { gap ->
            when (gap) {
                ReadinessGap.MICROPHONE -> context.getString(R.string.readiness_gap_microphone)
                ReadinessGap.TEXT_MODEL -> context.getString(R.string.readiness_gap_text_model)
                ReadinessGap.VOICE_STT -> context.getString(R.string.readiness_gap_voice_stt)
                ReadinessGap.VOICE_TTS -> context.getString(R.string.readiness_gap_voice_tts)
            }
        }
        return context.getString(R.string.readiness_missing_intro, labels.joinToString("、"))
    }
}

object AppSessionReadiness {

    private val usableCredentials = setOf(V3CredentialStatus.SavedLocally, V3CredentialStatus.Verified)

    fun credentialUsable(status: V3CredentialStatus): Boolean = status in usableCredentials

    fun evaluateVoiceAssist(input: AppReadinessInput): AppReadinessResult {
        val modelReady = input.isLocalModelActiveAndLoaded ||
            (input.hasActiveTextModel && credentialUsable(input.activeTextModelStatus))
        val gaps = buildList {
            if (!input.microphoneGranted) add(ReadinessGap.MICROPHONE)
            if (!modelReady) {
                add(ReadinessGap.TEXT_MODEL)
            }
            if (!credentialUsable(input.voiceStt)) add(ReadinessGap.VOICE_STT)
            if (!credentialUsable(input.voiceTts)) add(ReadinessGap.VOICE_TTS)
        }
        return AppReadinessResult(gaps.isEmpty(), gaps)
    }

    fun evaluateTextChat(
        activeTextModelStatus: V3CredentialStatus,
        hasActiveTextModel: Boolean,
        isLocalModelActiveAndLoaded: Boolean = false,
    ): AppReadinessResult {
        val modelReady = isLocalModelActiveAndLoaded || (hasActiveTextModel && credentialUsable(activeTextModelStatus))
        val gaps = buildList {
            if (!modelReady) {
                add(ReadinessGap.TEXT_MODEL)
            }
        }
        return AppReadinessResult(gaps.isEmpty(), gaps)
    }

    fun workModelReady(
        profiles: List<TextModelProfile>,
        activeTextModelId: String?,
        statusById: Map<String, V3CredentialStatus>,
    ): Boolean {
        val active = activeTextModelId?.takeIf { id -> profiles.any { it.id == id } } ?: return false
        return credentialUsable(statusById[active] ?: V3CredentialStatus.NotConfigured)
    }

    fun activeTextStatus(
        activeTextModelId: String?,
        statusById: Map<String, V3CredentialStatus>,
    ): V3CredentialStatus {
        val id = activeTextModelId ?: return V3CredentialStatus.NotConfigured
        return statusById[id] ?: V3CredentialStatus.NotConfigured
    }
}