package com.aqaraassistant.app.automation

import com.aqaraassistant.app.storage.AiSceneAction
import java.util.UUID

enum class AutomationTriggerKind {
    TIME,
    BLUETOOTH,
    WIFI,
    GEOFENCE,
    AQARA_SENSOR,
}

enum class AutomationConstraintKind {
    TIME_WINDOW,
    WEEKDAY,
}

enum class AutomationConstraintLogic {
    AND,
    OR,
}

enum class AutomationActionKind {
    DEVICE_CONTROL,
    RUN_SCENE,
    SPEAK,
    NOTIFY,
    DELAY,
}

enum class SensorCompareOp {
    GT,
    GTE,
    LT,
    LTE,
    EQ,
    CHANGED_TO,
}

enum class SensorField {
    TEMPERATURE,
    HUMIDITY,
    ILLUMINANCE,
    CONTACT,
    MOTION,
    POWER,
    ;

    companion object {
        fun fromWire(raw: String): SensorField? = when (raw.lowercase()) {
            "temperature", "temp" -> TEMPERATURE
            "humidity" -> HUMIDITY
            "illuminance", "lux", "brightness" -> ILLUMINANCE
            "contact", "door" -> CONTACT
            "motion", "occupancy" -> MOTION
            "power", "on_off" -> POWER
            else -> null
        }
    }
}

data class AutomationTimeTrigger(
    val hour: Int,
    val minute: Int,
    val weekdays: Set<Int> = emptySet(), // 1=Mon .. 7=Sun; empty = every day
)

data class AutomationBluetoothTrigger(
    val deviceAddress: String,
    val displayName: String = "",
    val onConnect: Boolean = true,
)

data class AutomationWifiTrigger(
    val ssid: String,
    val onConnect: Boolean = true,
)

data class AutomationGeofenceTrigger(
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Float,
    val onEnter: Boolean = true,
)

data class AutomationSensorTrigger(
    val endpointId: String,
    val deviceName: String = "",
    val field: SensorField,
    val operator: SensorCompareOp,
    val threshold: String,
)

data class AutomationTrigger(
    val kind: AutomationTriggerKind,
    val time: AutomationTimeTrigger? = null,
    val bluetooth: AutomationBluetoothTrigger? = null,
    val wifi: AutomationWifiTrigger? = null,
    val geofence: AutomationGeofenceTrigger? = null,
    val sensor: AutomationSensorTrigger? = null,
)

data class AutomationTimeWindowConstraint(
    val startHour: Int,
    val startMinute: Int,
    val endHour: Int,
    val endMinute: Int,
)

data class AutomationWeekdayConstraint(
    val weekdays: Set<Int>,
)

data class AutomationConstraint(
    val kind: AutomationConstraintKind,
    val timeWindow: AutomationTimeWindowConstraint? = null,
    val weekday: AutomationWeekdayConstraint? = null,
)

data class AutomationDeviceAction(
    val deviceQuery: String,
    val roomName: String? = null,
    val power: String? = null,
    val brightness: Int? = null,
    val colorTempKelvin: Int? = null,
    val color: String? = null,
) {
    fun toAiSceneAction(): AiSceneAction = AiSceneAction(
        deviceQuery = deviceQuery,
        roomName = roomName,
        power = power,
        brightness = brightness,
        colorTempKelvin = colorTempKelvin,
        color = color,
    )
}

data class AutomationAction(
    val kind: AutomationActionKind,
    val device: AutomationDeviceAction? = null,
    val sceneId: String? = null,
    val sceneName: String? = null,
    val speakText: String? = null,
    val notifyTitle: String? = null,
    val notifyBody: String? = null,
    val delaySeconds: Int = 0,
    val delayMinutes: Int = 0,
)

/** Phone-side automation rule: trigger + optional constraints + actions. */
data class LocalAutomationRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val enabled: Boolean = true,
    val trigger: AutomationTrigger,
    val constraints: List<AutomationConstraint> = emptyList(),
    /** New-format multi-conditions; when empty, [AutomationRuleCompat] derives from trigger + constraints. */
    val conditions: List<AutomationCondition> = emptyList(),
    val constraintLogic: AutomationConstraintLogic = AutomationConstraintLogic.AND,
    val actions: List<AutomationAction>,
    val cooldownSeconds: Int = 60,
    val debounceMs: Long = 30_000L,
    val lastTriggeredAtMs: Long? = null,
    val lastSensorSnapshot: String? = null,
    /** When true, automatically set [enabled] to false after a successful automated run. */
    val executeOnce: Boolean = false,
)

data class AutomationRuntimeConfig(
    val sensorPollIntervalSeconds: Int = 60,
)