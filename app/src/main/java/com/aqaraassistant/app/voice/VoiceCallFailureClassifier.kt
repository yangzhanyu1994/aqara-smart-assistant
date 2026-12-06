package com.aqaraassistant.app.voice

import com.aqaraassistant.voice.DoubaoAsrFailure
import com.aqaraassistant.voice.DoubaoTtsFailure
import com.aqaraassistant.voice.VoiceResolutionFailure
import com.aqaraassistant.voice.VoiceState

enum class VoiceCallFailureKind {
    NO_SPEECH,
    TRANSPORT,
    AUTH,
    BUSY,
    LLM,
    MCP,
    LOCAL_PLAYBACK,
    OTHER,
}

data class VoiceCallUserPresentation(
    val kind: VoiceCallFailureKind?,
    val statusLine: String,
    val showReconnectChip: Boolean,
    val useErrorOrb: Boolean,
    val autoContinueCall: Boolean,
)

fun voiceCallPresentation(state: VoiceState): VoiceCallUserPresentation = when (state) {
    VoiceState.Idle -> VoiceCallUserPresentation(
        kind = null,
        statusLine = "语音通话已就绪",
        showReconnectChip = false,
        useErrorOrb = false,
        autoContinueCall = false,
    )
    is VoiceState.Listening -> VoiceCallUserPresentation(
        kind = null,
        statusLine = "正在听…",
        showReconnectChip = false,
        useErrorOrb = false,
        autoContinueCall = false,
    )
    is VoiceState.Resolving, is VoiceState.AwaitingDeviceResult -> VoiceCallUserPresentation(
        kind = null,
        statusLine = "思考中…",
        showReconnectChip = false,
        useErrorOrb = false,
        autoContinueCall = false,
    )
    is VoiceState.Speaking -> VoiceCallUserPresentation(
        kind = null,
        statusLine = "正在说…",
        showReconnectChip = false,
        useErrorOrb = false,
        autoContinueCall = false,
    )
    is VoiceState.NoSpeech -> VoiceCallUserPresentation(
        kind = VoiceCallFailureKind.NO_SPEECH,
        statusLine = "没听清，也没检测到说话",
        showReconnectChip = false,
        useErrorOrb = false,
        autoContinueCall = true,
    )
    is VoiceState.Interrupted -> VoiceCallUserPresentation(
        kind = null,
        statusLine = "语音通话已就绪",
        showReconnectChip = false,
        useErrorOrb = false,
        autoContinueCall = false,
    )
    is VoiceState.Completed -> VoiceCallUserPresentation(
        kind = null,
        statusLine = "语音通话已就绪",
        showReconnectChip = false,
        useErrorOrb = false,
        autoContinueCall = true,
    )
    is VoiceState.Failed -> classifyFailed(state)
}

internal fun classifyFailed(state: VoiceState.Failed): VoiceCallUserPresentation {
    state.asrFailure?.let { return classifyAsr(it, state.phase) }
    state.resolutionFailure?.let { return classifyResolution(it) }
    state.synthesisFailure?.let { return classifyTts(it, state.outcome) }
    return when (state.phase) {
        VoiceState.Phase.RECOGNITION -> VoiceCallUserPresentation(
            kind = VoiceCallFailureKind.OTHER,
            statusLine = "没听清，请再说一次",
            showReconnectChip = false,
            useErrorOrb = false,
            autoContinueCall = true,
        )
        VoiceState.Phase.RESOLUTION -> VoiceCallUserPresentation(
            kind = VoiceCallFailureKind.LLM,
            statusLine = "模型回复失败",
            showReconnectChip = false,
            useErrorOrb = true,
            autoContinueCall = true,
        )
        VoiceState.Phase.PLAYBACK -> VoiceCallUserPresentation(
            kind = VoiceCallFailureKind.LOCAL_PLAYBACK,
            statusLine = "播报未完成，请检查音量或蓝牙",
            showReconnectChip = false,
            useErrorOrb = false,
            autoContinueCall = true,
        )
    }
}

private fun classifyAsr(reason: DoubaoAsrFailure, phase: VoiceState.Phase): VoiceCallUserPresentation {
    if (phase == VoiceState.Phase.RECOGNITION && reason == DoubaoAsrFailure.TIMEOUT) {
        return VoiceCallUserPresentation(
            kind = VoiceCallFailureKind.NO_SPEECH,
            statusLine = "没听清，也没检测到说话",
            showReconnectChip = false,
            useErrorOrb = false,
            autoContinueCall = true,
        )
    }
    return when (reason) {
        DoubaoAsrFailure.MISSING_KEY -> VoiceCallUserPresentation(
            kind = VoiceCallFailureKind.AUTH,
            statusLine = "语音服务鉴权失败",
            showReconnectChip = false,
            useErrorOrb = true,
            autoContinueCall = false,
        )
        DoubaoAsrFailure.SERVICE -> VoiceCallUserPresentation(
            kind = VoiceCallFailureKind.BUSY,
            statusLine = "服务繁忙，请稍后再试",
            showReconnectChip = false,
            useErrorOrb = true,
            autoContinueCall = true,
        )
        DoubaoAsrFailure.TRANSPORT -> VoiceCallUserPresentation(
            kind = VoiceCallFailureKind.TRANSPORT,
            statusLine = "网络断开",
            showReconnectChip = true,
            useErrorOrb = true,
            autoContinueCall = true,
        )
        DoubaoAsrFailure.TIMEOUT -> VoiceCallUserPresentation(
            kind = VoiceCallFailureKind.NO_SPEECH,
            statusLine = "没听清，也没检测到说话",
            showReconnectChip = false,
            useErrorOrb = false,
            autoContinueCall = true,
        )
        DoubaoAsrFailure.PROTOCOL, DoubaoAsrFailure.INVALID_AUDIO -> VoiceCallUserPresentation(
            kind = VoiceCallFailureKind.OTHER,
            statusLine = "识别遇到问题，请重试",
            showReconnectChip = false,
            useErrorOrb = true,
            autoContinueCall = true,
        )
    }
}

private fun classifyResolution(failure: VoiceResolutionFailure): VoiceCallUserPresentation = when (failure) {
    VoiceResolutionFailure.LLM_AUTH -> VoiceCallUserPresentation(
        kind = VoiceCallFailureKind.AUTH,
        statusLine = "模型鉴权失败，请检查 API Key",
        showReconnectChip = false,
        useErrorOrb = true,
        autoContinueCall = false,
    )
    VoiceResolutionFailure.LLM_RATE_LIMIT -> VoiceCallUserPresentation(
        kind = VoiceCallFailureKind.BUSY,
        statusLine = "服务繁忙，请稍后再试",
        showReconnectChip = false,
        useErrorOrb = true,
        autoContinueCall = true,
    )
    VoiceResolutionFailure.LLM_ERROR -> VoiceCallUserPresentation(
        kind = VoiceCallFailureKind.LLM,
        statusLine = "模型回复失败",
        showReconnectChip = false,
        useErrorOrb = true,
        autoContinueCall = true,
    )
    VoiceResolutionFailure.MCP_DEVICE -> VoiceCallUserPresentation(
        kind = VoiceCallFailureKind.MCP,
        statusLine = "设备控制失败",
        showReconnectChip = false,
        useErrorOrb = true,
        autoContinueCall = true,
    )
}

private fun classifyTts(reason: DoubaoTtsFailure, outcome: com.aqaraassistant.voice.DeviceOutcome?): VoiceCallUserPresentation {
    if (outcome != null) {
        return VoiceCallUserPresentation(
            kind = VoiceCallFailureKind.MCP,
            statusLine = "设备控制失败",
            showReconnectChip = false,
            useErrorOrb = true,
            autoContinueCall = true,
        )
    }
    return when (reason) {
        DoubaoTtsFailure.MISSING_CREDENTIALS -> VoiceCallUserPresentation(
            kind = VoiceCallFailureKind.AUTH,
            statusLine = "语音服务鉴权失败",
            showReconnectChip = false,
            useErrorOrb = true,
            autoContinueCall = false,
        )
        DoubaoTtsFailure.HTTP, DoubaoTtsFailure.SERVICE -> VoiceCallUserPresentation(
            kind = VoiceCallFailureKind.BUSY,
            statusLine = "服务繁忙，请稍后再试",
            showReconnectChip = false,
            useErrorOrb = true,
            autoContinueCall = true,
        )
        DoubaoTtsFailure.TIMEOUT, DoubaoTtsFailure.TRANSPORT -> VoiceCallUserPresentation(
            kind = VoiceCallFailureKind.TRANSPORT,
            statusLine = "连接异常，可点击重连",
            showReconnectChip = true,
            useErrorOrb = true,
            autoContinueCall = true,
        )
        DoubaoTtsFailure.INVALID_INPUT, DoubaoTtsFailure.PROTOCOL -> VoiceCallUserPresentation(
            kind = VoiceCallFailureKind.OTHER,
            statusLine = "播报未完成，文字回复已显示",
            showReconnectChip = false,
            useErrorOrb = false,
            autoContinueCall = true,
        )
    }
}