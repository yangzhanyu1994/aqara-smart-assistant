package com.aqaraassistant.app.proactive

object ProactiveCopyTemplates {

    fun build(pattern: MinedProactivePattern, trigger: ProactiveTriggerKind): Pair<String, String> {
        val actionLine = when (pattern.kind) {
            ProactiveOperationKind.DEVICE_CONTROL -> pattern.deviceAction?.summary() ?: "调整设备"
            ProactiveOperationKind.RUN_SCENE -> "执行场景「${pattern.sceneName.orEmpty()}」"
            ProactiveOperationKind.VOICE_DIAGNOSTIC -> "语音通话诊断"
        }
        val whenLine = when (trigger) {
            ProactiveTriggerKind.HABIT_TIME ->
                "快到您平时 ${pattern.typicalHour}:${pattern.typicalMinute.toString().padStart(2, '0')} 左右的操作时间了"
            ProactiveTriggerKind.WIFI_CONNECTED ->
                "已连上${pattern.contextWifi?.let { "「$it」" } ?: "常用 Wi‑Fi"}"
            ProactiveTriggerKind.BLUETOOTH_CONNECTED ->
                "已连接${pattern.contextBluetooth?.let { "「$it」" } ?: "车载蓝牙"}"
            ProactiveTriggerKind.GEOFENCE_ENTER -> "您刚到常用位置附近"
            ProactiveTriggerKind.SENSOR_ACTIVITY -> "家里传感器状态有变化"
        }
        return "主动智能建议" to "$whenLine，要帮您$actionLine 吗？（基于本机历史，未经确认不会自动执行）"
    }
}