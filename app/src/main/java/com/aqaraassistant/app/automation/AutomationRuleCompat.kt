package com.aqaraassistant.app.automation

/**
 * Backward-compatible view of [LocalAutomationRule]: new rules store [LocalAutomationRule.conditions];
 * legacy rules use [LocalAutomationRule.trigger] + [LocalAutomationRule.constraints].
 */
object AutomationRuleCompat {

    fun resolvedConditions(rule: LocalAutomationRule): List<AutomationCondition> =
        if (rule.conditions.isNotEmpty()) {
            rule.conditions
        } else {
            migrateLegacy(rule.trigger, rule.constraints)
        }

    fun migrateLegacy(
        trigger: AutomationTrigger,
        constraints: List<AutomationConstraint>,
    ): List<AutomationCondition> {
        val list = mutableListOf<AutomationCondition>()
        when (trigger.kind) {
            AutomationTriggerKind.TIME ->
                trigger.time?.let { list += AutomationCondition(kind = AutomationConditionKind.TIME, time = it) }
            AutomationTriggerKind.WIFI ->
                trigger.wifi?.let { list += AutomationCondition(kind = AutomationConditionKind.WIFI, wifi = it) }
            AutomationTriggerKind.BLUETOOTH ->
                trigger.bluetooth?.let {
                    list += AutomationCondition(kind = AutomationConditionKind.BLUETOOTH, bluetooth = it)
                }
            AutomationTriggerKind.GEOFENCE ->
                trigger.geofence?.let {
                    list += AutomationCondition(kind = AutomationConditionKind.GEOFENCE, geofence = it)
                }
            AutomationTriggerKind.AQARA_SENSOR ->
                trigger.sensor?.let {
                    list += AutomationCondition(kind = AutomationConditionKind.AQARA_SENSOR, sensor = it)
                }
        }
        constraints.forEach { c ->
            when (c.kind) {
                AutomationConstraintKind.TIME_WINDOW ->
                    c.timeWindow?.let { tw ->
                        list += AutomationCondition(kind = AutomationConditionKind.TIME_WINDOW, timeWindow = tw)
                    }
                AutomationConstraintKind.WEEKDAY ->
                    c.weekday?.let { wd ->
                        list += AutomationCondition(kind = AutomationConditionKind.WEEKDAY, weekday = wd)
                    }
            }
        }
        return list
    }

    fun legacyTrigger(conditions: List<AutomationCondition>): AutomationTrigger {
        val first = conditions.firstOrNull { it.isEventKind() } ?: conditions.firstOrNull()
        return first?.toTrigger()
            ?: AutomationTrigger(AutomationTriggerKind.TIME, time = AutomationTimeTrigger(8, 0))
    }

    fun legacyConstraints(conditions: List<AutomationCondition>): List<AutomationConstraint> =
        conditions.mapNotNull { it.toLegacyConstraint() }

    fun normalize(rule: LocalAutomationRule): LocalAutomationRule {
        val cond = resolvedConditions(rule)
        return rule.copy(
            conditions = cond,
            trigger = legacyTrigger(cond),
            constraints = legacyConstraints(cond),
        )
    }
}

enum class AutomationConditionKind {
    TIME,
    TIME_WINDOW,
    WEEKDAY,
    WIFI,
    BLUETOOTH,
    GEOFENCE,
    AQARA_SENSOR,
}

data class AutomationCondition(
    val kind: AutomationConditionKind,
    val time: AutomationTimeTrigger? = null,
    val timeWindow: AutomationTimeWindowConstraint? = null,
    val weekday: AutomationWeekdayConstraint? = null,
    val wifi: AutomationWifiTrigger? = null,
    val bluetooth: AutomationBluetoothTrigger? = null,
    val geofence: AutomationGeofenceTrigger? = null,
    val sensor: AutomationSensorTrigger? = null,
) {
    fun isEventKind(): Boolean = when (kind) {
        AutomationConditionKind.TIME,
        AutomationConditionKind.WIFI,
        AutomationConditionKind.BLUETOOTH,
        AutomationConditionKind.GEOFENCE,
        AutomationConditionKind.AQARA_SENSOR,
        -> true
        AutomationConditionKind.TIME_WINDOW,
        AutomationConditionKind.WEEKDAY,
        -> false
    }

    fun toTrigger(): AutomationTrigger = when (kind) {
        AutomationConditionKind.TIME ->
            AutomationTrigger(AutomationTriggerKind.TIME, time = time)
        AutomationConditionKind.WIFI ->
            AutomationTrigger(AutomationTriggerKind.WIFI, wifi = wifi)
        AutomationConditionKind.BLUETOOTH ->
            AutomationTrigger(AutomationTriggerKind.BLUETOOTH, bluetooth = bluetooth)
        AutomationConditionKind.GEOFENCE ->
            AutomationTrigger(AutomationTriggerKind.GEOFENCE, geofence = geofence)
        AutomationConditionKind.AQARA_SENSOR ->
            AutomationTrigger(AutomationTriggerKind.AQARA_SENSOR, sensor = sensor)
        AutomationConditionKind.TIME_WINDOW,
        AutomationConditionKind.WEEKDAY,
        -> AutomationTrigger(AutomationTriggerKind.TIME, time = AutomationTimeTrigger(8, 0))
    }

    fun toLegacyConstraint(): AutomationConstraint? = when (kind) {
        AutomationConditionKind.TIME_WINDOW ->
            timeWindow?.let {
                AutomationConstraint(AutomationConstraintKind.TIME_WINDOW, timeWindow = it)
            }
        AutomationConditionKind.WEEKDAY ->
            weekday?.let { AutomationConstraint(AutomationConstraintKind.WEEKDAY, weekday = it) }
        else -> null
    }
}

data class AutomationStateContext(
    val wifiSsid: String?,
    val wifiConnected: Boolean,
    val bluetoothConnectedAddresses: Set<String> = emptySet(),
    val latitude: Double? = null,
    val longitude: Double? = null,
    val sensorAttributesByEndpoint: Map<String, Map<String, String>> = emptyMap(),
    val geofenceWasInsideByKey: Map<String, Boolean> = emptyMap(),
)