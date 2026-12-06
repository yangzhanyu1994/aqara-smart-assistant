package com.aqaraassistant.app.proactive

import com.aqaraassistant.app.storage.AiSceneAction
import java.util.UUID

enum class ProactiveOperationKind {
    DEVICE_CONTROL,
    RUN_SCENE,
    VOICE_DIAGNOSTIC,
}

data class ProactiveContextSnapshot(
    val wifiSsid: String? = null,
    val bluetoothAddress: String? = null,
    val bluetoothName: String? = null,
    val locationLabel: String? = null,
)

data class ProactiveOperationLogEntry(
    val id: String = UUID.randomUUID().toString(),
    val atMs: Long = System.currentTimeMillis(),
    val weekday: Int, // 1=Mon .. 7=Sun
    val minuteOfDay: Int,
    val kind: ProactiveOperationKind,
    val actionKey: String,
    val deviceAction: AiSceneAction? = null,
    val sceneId: String? = null,
    val sceneName: String? = null,
    val context: ProactiveContextSnapshot = ProactiveContextSnapshot(),
) {
    fun displaySummary(): String = when (kind) {
        ProactiveOperationKind.DEVICE_CONTROL -> deviceAction?.summary() ?: actionKey
        ProactiveOperationKind.RUN_SCENE -> sceneName ?: sceneId ?: actionKey
        ProactiveOperationKind.VOICE_DIAGNOSTIC -> actionKey
    }
}

enum class ProactiveTriggerKind {
    HABIT_TIME,
    WIFI_CONNECTED,
    BLUETOOTH_CONNECTED,
    GEOFENCE_ENTER,
    SENSOR_ACTIVITY,
}

data class ProactiveProposedAction(
    val kind: ProactiveOperationKind,
    val deviceAction: AiSceneAction? = null,
    val sceneId: String? = null,
    val sceneName: String? = null,
)

data class ProactiveRecommendation(
    val id: String = UUID.randomUUID().toString(),
    val patternKey: String,
    val title: String,
    val body: String,
    val confidence: Float,
    val triggerKind: ProactiveTriggerKind,
    val action: ProactiveProposedAction,
    val typicalHour: Int = 0,
    val typicalMinute: Int = 0,
    val weekdays: Set<Int> = emptySet(),
    val contextWifi: String? = null,
    val contextBluetooth: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class ProactiveRecommendationCard(
    val id: String,
    val title: String,
    val body: String,
    val confidencePercent: Int,
)

fun ProactiveRecommendation.toCard(): ProactiveRecommendationCard =
    ProactiveRecommendationCard(
        id = id,
        title = title,
        body = body,
        confidencePercent = (confidence.coerceIn(0f, 1f) * 100).toInt(),
    )

data class MinedProactivePattern(
    val patternKey: String,
    val kind: ProactiveOperationKind,
    val deviceAction: AiSceneAction?,
    val sceneId: String?,
    val sceneName: String?,
    val typicalHour: Int,
    val typicalMinute: Int,
    val weekdays: Set<Int>,
    val contextWifi: String?,
    val contextBluetooth: String?,
    val occurrences: Int,
    val confidence: Float,
)

data class ProactiveIntelligencePrefs(
    val enabled: Boolean = true,
    val dailyPushLimit: Int = DEFAULT_DAILY_PUSH_LIMIT,
    val dndStartHour: Int = 22,
    val dndEndHour: Int = 8,
    val minPatternCount: Int = DEFAULT_MIN_PATTERN_COUNT,
    val minConfidence: Float = DEFAULT_MIN_CONFIDENCE,
) {
    companion object {
        const val DEFAULT_DAILY_PUSH_LIMIT = 3
        const val DEFAULT_MIN_PATTERN_COUNT = 3
        const val DEFAULT_MIN_CONFIDENCE = 0.55f
        const val HABIT_TIME_WINDOW_MINUTES = 30
    }
}