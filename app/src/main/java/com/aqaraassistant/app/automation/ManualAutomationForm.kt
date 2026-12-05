package com.aqaraassistant.app.automation

import java.util.UUID

/** Form → [LocalAutomationRule] for the manual editor (unit-tested). */
object ManualAutomationForm {

    enum class ConditionType {
        TIME,
        TIME_WINDOW,
        WEEKDAY,
        WIFI,
        BLUETOOTH,
        GEOFENCE,
        AQARA_SENSOR,
    }

    data class ConditionLine(
        val type: ConditionType,
        val timeText: String = "08:00",
        val weekdayMask: Set<Int> = emptySet(),
        val windowStart: String = "",
        val windowEnd: String = "",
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
    )

    enum class ActionType {
        DEVICE,
        SCENE,
        SPEAK,
        NOTIFY,
        DELAY,
    }

    data class ActionLine(
        val type: ActionType,
        val deviceQuery: String = "",
        val roomName: String = "",
        val powerOn: Boolean = true,
        val brightness: Int? = null,
        val sceneId: String = "",
        val sceneName: String = "",
        val speakText: String = "",
        val notifyTitle: String = "",
        val notifyBody: String = "",
        val delaySeconds: String = "0",
        val delayMinutes: String = "0",
    )

    data class Input(
        val name: String,
        val existingId: String? = null,
        val enabled: Boolean = true,
        val conditionLogic: AutomationConstraintLogic = AutomationConstraintLogic.AND,
        val conditions: List<ConditionLine>,
        val actions: List<ActionLine>,
    )

    fun fromRule(rule: LocalAutomationRule): Input {
        val conds = AutomationRuleCompat.resolvedConditions(rule).map { c ->
            when (c.kind) {
                AutomationConditionKind.TIME -> {
                    val t = c.time!!
                    ConditionLine(
                        type = ConditionType.TIME,
                        timeText = formatHm(t.hour, t.minute),
                        weekdayMask = t.weekdays,
                    )
                }
                AutomationConditionKind.TIME_WINDOW -> {
                    val tw = c.timeWindow!!
                    ConditionLine(
                        type = ConditionType.TIME_WINDOW,
                        windowStart = formatHm(tw.startHour, tw.startMinute),
                        windowEnd = formatHm(tw.endHour, tw.endMinute),
                    )
                }
                AutomationConditionKind.WEEKDAY ->
                    ConditionLine(type = ConditionType.WEEKDAY, weekdayMask = c.weekday!!.weekdays)
                AutomationConditionKind.WIFI -> {
                    val w = c.wifi!!
                    ConditionLine(type = ConditionType.WIFI, wifiSsid = w.ssid, wifiOnConnect = w.onConnect)
                }
                AutomationConditionKind.BLUETOOTH -> {
                    val b = c.bluetooth!!
                    ConditionLine(
                        type = ConditionType.BLUETOOTH,
                        btAddress = b.deviceAddress,
                        btName = b.displayName,
                        btOnConnect = b.onConnect,
                    )
                }
                AutomationConditionKind.GEOFENCE -> {
                    val g = c.geofence!!
                    ConditionLine(
                        type = ConditionType.GEOFENCE,
                        geoLat = g.latitude.toString(),
                        geoLon = g.longitude.toString(),
                        geoRadius = g.radiusMeters.toInt().toString(),
                        geoOnEnter = g.onEnter,
                    )
                }
                AutomationConditionKind.AQARA_SENSOR -> {
                    val s = c.sensor!!
                    ConditionLine(
                        type = ConditionType.AQARA_SENSOR,
                        sensorEndpoint = s.endpointId,
                        sensorName = s.deviceName,
                        sensorField = s.field,
                        sensorOperator = s.operator,
                        sensorThreshold = s.threshold,
                    )
                }
            }
        }.ifEmpty {
            listOf(ConditionLine(type = ConditionType.TIME))
        }
        val actions = rule.actions.map { action ->
            when (action.kind) {
                AutomationActionKind.DEVICE_CONTROL -> {
                    val d = action.device!!
                    ActionLine(
                        type = ActionType.DEVICE,
                        deviceQuery = d.deviceQuery,
                        roomName = d.roomName.orEmpty(),
                        powerOn = d.power != "off",
                        brightness = d.brightness,
                    )
                }
                AutomationActionKind.RUN_SCENE -> ActionLine(
                    type = ActionType.SCENE,
                    sceneId = action.sceneId.orEmpty(),
                    sceneName = action.sceneName.orEmpty(),
                )
                AutomationActionKind.SPEAK -> ActionLine(type = ActionType.SPEAK, speakText = action.speakText.orEmpty())
                AutomationActionKind.NOTIFY -> ActionLine(
                    type = ActionType.NOTIFY,
                    notifyTitle = action.notifyTitle.orEmpty(),
                    notifyBody = action.notifyBody.orEmpty(),
                )
                AutomationActionKind.DELAY -> ActionLine(
                    type = ActionType.DELAY,
                    delaySeconds = action.delaySeconds.toString(),
                    delayMinutes = action.delayMinutes.toString(),
                )
            }
        }.ifEmpty { listOf(ActionLine(type = ActionType.DEVICE)) }
        return Input(
            name = rule.name,
            existingId = rule.id,
            enabled = rule.enabled,
            conditionLogic = rule.constraintLogic,
            conditions = conds,
            actions = actions,
        )
    }

    fun build(input: Input): Result<LocalAutomationRule> {
        val trimmedName = input.name.trim()
        if (trimmedName.isEmpty()) return Result.failure(IllegalArgumentException("请填写规则名称"))
        if (input.conditions.isEmpty()) return Result.failure(IllegalArgumentException("请至少添加一个条件"))
        val conditions = input.conditions.mapNotNull { lineToCondition(it) }
        if (conditions.isEmpty()) return Result.failure(IllegalArgumentException("条件无效"))
        if (input.actions.isEmpty()) return Result.failure(IllegalArgumentException("请至少添加一个动作"))
        val actions = input.actions.mapNotNull { lineToAction(it) }
        if (actions.isEmpty()) return Result.failure(IllegalArgumentException("动作无效"))
        val trigger = AutomationRuleCompat.legacyTrigger(conditions)
        val constraints = AutomationRuleCompat.legacyConstraints(conditions)
        return Result.success(
            LocalAutomationRule(
                id = input.existingId ?: UUID.randomUUID().toString(),
                name = trimmedName,
                enabled = input.enabled,
                trigger = trigger,
                constraints = constraints,
                conditions = conditions,
                constraintLogic = input.conditionLogic,
                actions = actions,
            ),
        )
    }

    private fun lineToCondition(line: ConditionLine): AutomationCondition? {
        return when (line.type) {
        ConditionType.TIME -> {
            val m = Regex("^(\\d{1,2}):(\\d{2})$").matchEntire(line.timeText.trim()) ?: return null
            val h = m.groupValues[1].toIntOrNull()?.coerceIn(0, 23) ?: return null
            val min = m.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: return null
            AutomationCondition(
                kind = AutomationConditionKind.TIME,
                time = AutomationTimeTrigger(h, min, line.weekdayMask),
            )
        }
        ConditionType.TIME_WINDOW -> {
            val start = parseHm(line.windowStart) ?: return null
            val end = parseHm(line.windowEnd) ?: return null
            AutomationCondition(
                kind = AutomationConditionKind.TIME_WINDOW,
                timeWindow = AutomationTimeWindowConstraint(start.first, start.second, end.first, end.second),
            )
        }
        ConditionType.WEEKDAY ->
            AutomationCondition(
                kind = AutomationConditionKind.WEEKDAY,
                weekday = AutomationWeekdayConstraint(line.weekdayMask),
            )
        ConditionType.WIFI -> {
            val ssid = line.wifiSsid.trim()
            if (ssid.isEmpty()) return null
            AutomationCondition(
                kind = AutomationConditionKind.WIFI,
                wifi = AutomationWifiTrigger(ssid, line.wifiOnConnect),
            )
        }
        ConditionType.BLUETOOTH -> {
            val addr = line.btAddress.trim()
            if (addr.isEmpty()) return null
            AutomationCondition(
                kind = AutomationConditionKind.BLUETOOTH,
                bluetooth = AutomationBluetoothTrigger(addr, line.btName.trim(), line.btOnConnect),
            )
        }
        ConditionType.GEOFENCE -> {
            val lat = line.geoLat.trim().toDoubleOrNull() ?: return null
            val lon = line.geoLon.trim().toDoubleOrNull() ?: return null
            val r = line.geoRadius.trim().toFloatOrNull()?.coerceIn(50f, 5000f) ?: return null
            AutomationCondition(
                kind = AutomationConditionKind.GEOFENCE,
                geofence = AutomationGeofenceTrigger(lat, lon, r, line.geoOnEnter),
            )
        }
        ConditionType.AQARA_SENSOR -> {
            val ep = line.sensorEndpoint.trim()
            if (ep.isEmpty()) return null
            AutomationCondition(
                kind = AutomationConditionKind.AQARA_SENSOR,
                sensor = AutomationSensorTrigger(
                    endpointId = ep,
                    deviceName = line.sensorName.trim(),
                    field = line.sensorField,
                    operator = line.sensorOperator,
                    threshold = line.sensorThreshold.trim().ifBlank { "0" },
                ),
            )
        }
        }
    }

    private fun lineToAction(line: ActionLine): AutomationAction? {
        return when (line.type) {
        ActionType.DEVICE -> {
            val q = line.deviceQuery.trim()
            if (q.isEmpty()) return null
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
        ActionType.SCENE -> {
            val id = line.sceneId.trim()
            val name = line.sceneName.trim()
            if (id.isEmpty() && name.isEmpty()) return null
            AutomationAction(kind = AutomationActionKind.RUN_SCENE, sceneId = id.takeIf { it.isNotEmpty() }, sceneName = name.takeIf { it.isNotEmpty() })
        }
        ActionType.SPEAK -> {
            val t = line.speakText.trim()
            if (t.isEmpty()) return null
            AutomationAction(kind = AutomationActionKind.SPEAK, speakText = t)
        }
        ActionType.NOTIFY -> {
            val title = line.notifyTitle.trim()
            val body = line.notifyBody.trim()
            if (title.isEmpty() && body.isEmpty()) return null
            AutomationAction(kind = AutomationActionKind.NOTIFY, notifyTitle = title, notifyBody = body)
        }
        ActionType.DELAY -> {
            val sec = line.delaySeconds.trim().toIntOrNull()?.coerceIn(0, 86_400) ?: 0
            val min = line.delayMinutes.trim().toIntOrNull()?.coerceIn(0, 1_440) ?: 0
            if (sec == 0 && min == 0) return null
            AutomationAction(kind = AutomationActionKind.DELAY, delaySeconds = sec, delayMinutes = min)
        }
        }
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