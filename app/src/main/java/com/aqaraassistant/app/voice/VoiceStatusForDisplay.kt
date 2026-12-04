package com.aqaraassistant.app.voice

import com.aqaraassistant.voice.DeviceOutcome
import com.aqaraassistant.voice.VoiceState

/** Fixed diagnostics. No transcript, exception, turn ID, provider reply, or device metadata. */
internal fun voiceStatusForDisplay(state: VoiceState, inputFinished: Boolean): String = when (state) {
    VoiceState.Idle -> "不附带家庭数据"
    is VoiceState.Listening -> if (inputFinished) "正在等待最终转写" else "豆包实时转写"
    is VoiceState.Resolving -> "正在处理语音请求"
    is VoiceState.AwaitingDeviceResult -> "灯具操作需确认；结果以独立读取为准"
    is VoiceState.Speaking -> "正在播报" + knownDeviceStatus(state.outcome)
    is VoiceState.Completed -> "已完成播报" + knownDeviceStatus(state.outcome)
    is VoiceState.Interrupted -> "语音已停止；已发送的设备命令不会撤销"
    is VoiceState.NoSpeech -> "识别结束：没有可用语音"
    is VoiceState.Failed -> when (state.phase) {
        VoiceState.Phase.RECOGNITION -> "识别未完成；检查麦克风权限、语音识别配置或网络"
        VoiceState.Phase.RESOLUTION -> "请求未处理完；检查模型配置或网络"
        VoiceState.Phase.PLAYBACK -> "播报未完成；检查语音合成配置、媒体音量或网络" + knownDeviceStatus(state.outcome)
    }
}

private fun knownDeviceStatus(outcome: DeviceOutcome?): String = when (outcome) {
    null -> ""
    DeviceOutcome.CONFIRMED -> "；设备状态已独立核实"
    DeviceOutcome.REJECTED -> "；未发送设备命令"
    DeviceOutcome.UNKNOWN -> "；设备结果未核实，请先查状态再操作"
}
