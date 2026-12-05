package com.aqaraassistant.app.automation

import java.util.UUID

/** Form → [LocalAutomationRule] for the manual editor (unit-tested). */
object ManualAutomationForm {

    data class DeviceActionLine(
        val deviceQuery: String,
        val roomName: String = "",
        val powerOn: Boolean = true,
        val brightness: Int? = null,
    )

    data class Input(
        val name: String,
        val existingId: String? = null,
        val enabled: Boolean = true,
        val triggerKind: AutomationTriggerKind,
        val timeText: String = "08:00",
        val wifiSsid: String = "",
        val wifiOnConnect: Boolean = true,
        val btAddress: String = "",
        val btName: String = "",
        val btOnConnect: Boolean = true,
        val geoLat: String = "",
        val geoLon: String = "",
        val geoRadius: String = "200",
        val geoOnEnter: Boolean = true,
        val sensorEndpoint: String = "",
        val sensorName: String = "",
        val sensorField: SensorField = SensorField.TEMPERATURE,
        val sensorOperator: SensorCompareOp = SensorCompareOp.GT,
        val sensorThreshold: String = "28",
        val constraintLogic: AutomationConstraintLogic = AutomationConstraintLogic.AND,
        val windowStart: String = "",
        val windowEnd: String = "",
        val weekdayMask: Set<Int> = emptySet(),
        val deviceActions: List<DeviceActionLine>,
    )

    fun fromRule(rule: LocalAutomationRule): Input {
        val tw = rule.constraints.firstOrNull { it.kind == AutomationConstraintKind.TIME_WINDOW }?.timeWindow
        val wd = rule.constraints.firstOrNull { it.kind == AutomationConstraintKind.WEEKDAY }?.weekday?.weekdays.orEmpty()
        val windowStart = tw?.let { formatHm(it.startHour, it.startMinute) }.orEmpty()
        val windowEnd = tw?.let { formatHm(it.endHour, it.endMinute) }.orEmpty()
        val actions = rule.actions.mapNotNull { act ->
            val dev = act.device ?: return@mapNotNull null
            DeviceActionLine(
                deviceQuery = dev.deviceQuery,
                roomName = dev.roomName.orEmpty(),
                powerOn = dev.power != "off",
                brightness = dev.brightness,
            )
        }.ifEmpty { listOf(DeviceActionLine("")) }
        return when (rule.trigger.kind) {
            AutomationTriggerKind.TIME -> {
                val t = rule.trigger.time!!
                Input(
                    name = rule.name,
                    existingId = rule.id,
                    enabled = rule.enabled,
                    triggerKind = rule.trigger.kind,
                    timeText = formatHm(t.hour, t.minute),
                    weekdayMask = t.weekdays.ifEmpty { wd },
                    constraintLogic = rule.constraintLogic,
                    windowStart = windowStart,
                    windowEnd = windowEnd,
                    deviceActions = actions,
                )
            }
            AutomationTriggerKind.WIFI -> {
                val w = rule.trigger.wifi!!
                Input(
                    name = rule.name,
                    existingId = rule.id,
                    enabled = rule.enabled,
                    triggerKind = rule.trigger.kind,
                    wifiSsid = w.ssid,
                    wifiOnConnect = w.onConnect,
                    constraintLogic = rule.constraintLogic,
                    windowStart = windowStart,
                    windowEnd = windowEnd,
                    weekdayMask = wd,
                    deviceActions = actions,
                )
            }
            AutomationTriggerKind.BLUETOOTH -> {
                val b = rule.trigger.bluetooth!!
                Input(
                    name = rule.name,
                    existingId = rule.id,
                    enabled = rule.enabled,
                    triggerKind = rule.trigger.kind,
                    btAddress = b.deviceAddress,
                    btName = b.displayName,
                    btOnConnect = b.onConnect,
                    constraintLogic = rule.constraintLogic,
                    windowStart = windowStart,
                    windowEnd = windowEnd,
                    weekdayMask = wd,
                    deviceActions = actions,
                )
            }
            AutomationTriggerKind.GEOFENCE -> {
                val g = rule.trigger.geofence!!
                Input(
                    name = rule.name,
                    existingId = rule.id,
                    enabled = rule.enabled,
                    triggerKind = rule.trigger.kind,
                    geoLat = g.latitude.toString(),
                    geoLon = g.longitude.toString(),
                    geoRadius = g.radiusMeters.toInt().toString(),
                    geoOnEnter = g.onEnter,
                    constraintLogic = rule.constraintLogic,
                    windowStart = windowStart,
                    windowEnd = windowEnd,
                    weekdayMask = wd,
                    deviceActions = actions,
                )
            }
            AutomationTriggerKind.AQARA_SENSOR -> {
                val s = rule.trigger.sensor!!
                Input(
                    name = rule.name,
                    existingId = rule.id,
                    enabled = rule.enabled,
                    triggerKind = rule.trigger.kind,
                    sensorEndpoint = s.endpointId,
                    sensorName = s.deviceName,
                    sensorField = s.field,
                    sensorOperator = s.operator,
                    sensorThreshold = s.threshold,
                    constraintLogic = rule.constraintLogic,
                    windowStart = windowStart,
                    windowEnd = windowEnd,
                    weekdayMask = wd,
                    deviceActions = actions,
                )
            }
        }
    }

    fun build(input: Input): Result<LocalAutomationRule> {
        val trimmedName = input.name.trim()
        if (trimmedName.isEmpty()) return Result.failure(IllegalArgumentException("请填写规则名称"))
        if (input.deviceActions.isEmpty()) return Result.failure(IllegalArgumentException("请至少添加一个动作"))
        val actions = input.deviceActions.mapNotNull { line ->
            val q = line.deviceQuery.trim()
            if (q.isEmpty()) return@mapNotNull null
            AutomationAction(
                kind = AutomationActionKind.DEVICE_CONTROL,
                device = AutomationDeviceAction(
                    deviceQuery = q,
                    roomName = line.roomName.trim().takeIf { it.isNotEmpty() },
                    power = if (line.powerOn) "on" else "off",
                    brightness = line.brightness,
                ),
            )
        }
        if (actions.isEmpty()) return Result.failure(IllegalArgumentException("设备动作无效"))
        val trigger = buildTrigger(input) ?: return Result.failure(IllegalArgumentException("触发条件无效"))
        val constraints = buildConstraints(input)
        return Result.success(
            LocalAutomationRule(
                id = input.existingId ?: UUID.randomUUID().toString(),
                name = trimmedName,
                enabled = input.enabled,
                trigger = trigger,
                constraints = constraints,
                constraintLogic = input.constraintLogic,
                actions = actions,
            ),
        )
    }

    private fun buildTrigger(input: Input): AutomationTrigger? {
        return when (input.triggerKind) {
            AutomationTriggerKind.TIME -> {
                val m = Regex("^(\\d{1,2}):(\\d{2})$").matchEntire(input.timeText.trim()) ?: return null
                val h = m.groupValues[1].toIntOrNull()?.coerceIn(0, 23) ?: return null
                val min = m.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: return null
                AutomationTrigger(
                    kind = input.triggerKind,
                    time = AutomationTimeTrigger(h, min, input.weekdayMask),
                )
            }
            AutomationTriggerKind.WIFI -> {
                val ssid = input.wifiSsid.trim()
                if (ssid.isEmpty()) return null
                AutomationTrigger(kind = input.triggerKind, wifi = AutomationWifiTrigger(ssid, input.wifiOnConnect))
            }
            AutomationTriggerKind.BLUETOOTH -> {
                val addr = input.btAddress.trim()
                if (addr.isEmpty()) return null
                AutomationTrigger(
                    kind = input.triggerKind,
                    bluetooth = AutomationBluetoothTrigger(addr, input.btName.trim(), input.btOnConnect),
                )
            }
            AutomationTriggerKind.GEOFENCE -> {
                val lat = input.geoLat.trim().toDoubleOrNull() ?: return null
                val lon = input.geoLon.trim().toDoubleOrNull() ?: return null
                val r = input.geoRadius.trim().toFloatOrNull()?.coerceIn(50f, 5000f) ?: return null
                AutomationTrigger(
                    kind = input.triggerKind,
                    geofence = AutomationGeofenceTrigger(lat, lon, r, onEnter = input.geoOnEnter),
                )
            }
            AutomationTriggerKind.AQARA_SENSOR -> {
                val ep = input.sensorEndpoint.trim()
                if (ep.isEmpty()) return null
                AutomationTrigger(
                    kind = input.triggerKind,
                    sensor = AutomationSensorTrigger(
                        endpointId = ep,
                        deviceName = input.sensorName.trim(),
                        field = input.sensorField,
                        operator = input.sensorOperator,
                        threshold = input.sensorThreshold.trim().ifBlank { "0" },
                    ),
                )
            }
        }
    }

    private fun buildConstraints(input: Input): List<AutomationConstraint> {
        val list = mutableListOf<AutomationConstraint>()
        val weekdays = input.weekdayMask
        if (weekdays.isNotEmpty() && input.triggerKind != AutomationTriggerKind.TIME) {
            list += AutomationConstraint(
                kind = AutomationConstraintKind.WEEKDAY,
                weekday = AutomationWeekdayConstraint(weekdays),
            )
        }
        val start = parseHm(input.windowStart)
        val end = parseHm(input.windowEnd)
        if (start != null && end != null) {
            list += AutomationConstraint(
                kind = AutomationConstraintKind.TIME_WINDOW,
                timeWindow = AutomationTimeWindowConstraint(start.first, start.second, end.first, end.second),
            )
        }
        return list
    }

    private fun parseHm(raw: String): Pair<Int, Int>? {
        val m = Regex("^(\\d{1,2}):(\\d{2})$").matchEntire(raw.trim()) ?: return null
        val h = m.groupValues[1].toIntOrNull()?.coerceIn(0, 23) ?: return null
        val min = m.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: return null
        return h to min
    }

    private fun formatHm(hour: Int, minute: Int): String =
        "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
}