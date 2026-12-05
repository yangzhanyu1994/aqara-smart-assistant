package com.aqaraassistant.app.automation

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.UUID

object AutomationJsonCodec {

    fun encodeRule(rule: LocalAutomationRule): JsonObject = buildJsonObject {
        put("id", rule.id)
        put("name", rule.name)
        put("enabled", rule.enabled)
        val normalized = AutomationRuleCompat.normalize(rule)
        put("trigger", encodeTrigger(normalized.trigger))
        put("constraints", buildJsonArray { normalized.constraints.forEach { add(encodeConstraint(it)) } })
        put("conditions", buildJsonArray { normalized.conditions.forEach { add(encodeCondition(it)) } })
        put("constraintLogic", rule.constraintLogic.name)
        put("actions", buildJsonArray { rule.actions.forEach { add(encodeAction(it)) } })
        put("cooldownSeconds", rule.cooldownSeconds)
        put("debounceMs", rule.debounceMs)
        rule.lastTriggeredAtMs?.let { put("lastTriggeredAtMs", it) }
        rule.lastSensorSnapshot?.let { put("lastSensorSnapshot", it) }
        put("executeOnce", rule.executeOnce)
    }

    fun decodeRule(obj: JsonObject): LocalAutomationRule? {
        val name = (obj["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
        val id = (obj["id"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val actions = (obj["actions"] as? JsonArray).orEmpty().mapNotNull { decodeAction(it as? JsonObject ?: return@mapNotNull null) }
        if (actions.isEmpty()) return null
        val conditions = (obj["conditions"] as? JsonArray).orEmpty()
            .mapNotNull { decodeCondition(it as? JsonObject ?: return@mapNotNull null) }
        val trigger = decodeTrigger(obj["trigger"] as? JsonObject)
            ?: if (conditions.isNotEmpty()) AutomationRuleCompat.legacyTrigger(conditions) else return null
        if (name.isEmpty()) return null
        val constraints = (obj["constraints"] as? JsonArray).orEmpty()
            .mapNotNull { decodeConstraint(it as? JsonObject ?: return@mapNotNull null) }
        val logicRaw = (obj["constraintLogic"] as? JsonPrimitive)?.content.orEmpty()
        val constraintLogic = runCatching { AutomationConstraintLogic.valueOf(logicRaw) }.getOrDefault(AutomationConstraintLogic.AND)
        val resolvedConditions = conditions.ifEmpty { AutomationRuleCompat.migrateLegacy(trigger, constraints) }
        return LocalAutomationRule(
            id = id,
            name = name,
            enabled = (obj["enabled"] as? JsonPrimitive)?.booleanOrNull ?: true,
            trigger = trigger,
            constraints = constraints.ifEmpty { AutomationRuleCompat.legacyConstraints(resolvedConditions) },
            conditions = resolvedConditions,
            constraintLogic = constraintLogic,
            actions = actions,
            cooldownSeconds = ((obj["cooldownSeconds"] as? JsonPrimitive)?.intOrNull ?: 60).coerceIn(0, 86_400),
            debounceMs = ((obj["debounceMs"] as? JsonPrimitive)?.longOrNull ?: 30_000L).coerceIn(0L, 600_000L),
            lastTriggeredAtMs = (obj["lastTriggeredAtMs"] as? JsonPrimitive)?.longOrNull,
            lastSensorSnapshot = (obj["lastSensorSnapshot"] as? JsonPrimitive)?.content,
            executeOnce = (obj["executeOnce"] as? JsonPrimitive)?.booleanOrNull ?: false,
        )
    }

    fun encodeRules(rules: List<LocalAutomationRule>): String =
        buildJsonArray { rules.forEach { add(encodeRule(it)) } }.toString()

    fun decodeRules(raw: String): List<LocalAutomationRule> = try {
        val arr = kotlinx.serialization.json.Json.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
        arr.mapNotNull { decodeRule(it as? JsonObject ?: return@mapNotNull null) }
    } catch (_: Exception) {
        emptyList()
    }

    private fun encodeTrigger(t: AutomationTrigger): JsonObject = buildJsonObject {
        put("kind", t.kind.name)
        t.time?.let { put("time", encodeTime(it)) }
        t.bluetooth?.let { put("bluetooth", encodeBluetooth(it)) }
        t.wifi?.let { put("wifi", encodeWifi(it)) }
        t.geofence?.let { put("geofence", encodeGeofence(it)) }
        t.sensor?.let { put("sensor", encodeSensor(it)) }
    }

    private fun decodeTrigger(obj: JsonObject?): AutomationTrigger? {
        if (obj == null) return null
        val kind = runCatching { AutomationTriggerKind.valueOf((obj["kind"] as? JsonPrimitive)?.content.orEmpty()) }.getOrNull()
            ?: return null
        return AutomationTrigger(
            kind = kind,
            time = decodeTime(obj["time"] as? JsonObject),
            bluetooth = decodeBluetooth(obj["bluetooth"] as? JsonObject),
            wifi = decodeWifi(obj["wifi"] as? JsonObject),
            geofence = decodeGeofence(obj["geofence"] as? JsonObject),
            sensor = decodeSensor(obj["sensor"] as? JsonObject),
        )
    }

    private fun encodeTime(t: AutomationTimeTrigger): JsonObject = buildJsonObject {
        put("hour", t.hour)
        put("minute", t.minute)
        put("weekdays", buildJsonArray { t.weekdays.sorted().forEach { add(JsonPrimitive(it)) } })
    }

    private fun decodeTime(obj: JsonObject?): AutomationTimeTrigger? {
        if (obj == null) return null
        val hour = (obj["hour"] as? JsonPrimitive)?.intOrNull ?: return null
        val minute = (obj["minute"] as? JsonPrimitive)?.intOrNull ?: return null
        val weekdays = (obj["weekdays"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.intOrNull }
            .toSet()
        return AutomationTimeTrigger(hour.coerceIn(0, 23), minute.coerceIn(0, 59), weekdays)
    }

    private fun encodeBluetooth(b: AutomationBluetoothTrigger): JsonObject = buildJsonObject {
        put("deviceAddress", b.deviceAddress)
        put("displayName", b.displayName)
        put("onConnect", b.onConnect)
    }

    private fun decodeBluetooth(obj: JsonObject?): AutomationBluetoothTrigger? {
        if (obj == null) return null
        val addr = (obj["deviceAddress"] as? JsonPrimitive)?.content?.trim().orEmpty()
        if (addr.isEmpty()) return null
        return AutomationBluetoothTrigger(
            deviceAddress = addr,
            displayName = (obj["displayName"] as? JsonPrimitive)?.content.orEmpty(),
            onConnect = (obj["onConnect"] as? JsonPrimitive)?.booleanOrNull ?: true,
        )
    }

    private fun encodeWifi(w: AutomationWifiTrigger): JsonObject = buildJsonObject {
        put("ssid", w.ssid)
        put("onConnect", w.onConnect)
    }

    private fun decodeWifi(obj: JsonObject?): AutomationWifiTrigger? {
        if (obj == null) return null
        val ssid = (obj["ssid"] as? JsonPrimitive)?.content?.trim().orEmpty()
        if (ssid.isEmpty()) return null
        return AutomationWifiTrigger(ssid, (obj["onConnect"] as? JsonPrimitive)?.booleanOrNull ?: true)
    }

    private fun encodeGeofence(g: AutomationGeofenceTrigger): JsonObject = buildJsonObject {
        put("latitude", g.latitude)
        put("longitude", g.longitude)
        put("radiusMeters", g.radiusMeters)
        put("onEnter", g.onEnter)
    }

    private fun decodeGeofence(obj: JsonObject?): AutomationGeofenceTrigger? {
        if (obj == null) return null
        val lat = (obj["latitude"] as? JsonPrimitive)?.doubleOrNull ?: return null
        val lon = (obj["longitude"] as? JsonPrimitive)?.doubleOrNull ?: return null
        val radius = (obj["radiusMeters"] as? JsonPrimitive)?.floatOrNull ?: 100f
        return AutomationGeofenceTrigger(lat, lon, radius.coerceIn(50f, 5_000f), (obj["onEnter"] as? JsonPrimitive)?.booleanOrNull ?: true)
    }

    private fun encodeSensor(s: AutomationSensorTrigger): JsonObject = buildJsonObject {
        put("endpointId", s.endpointId)
        put("deviceName", s.deviceName)
        put("field", s.field.name)
        put("operator", s.operator.name)
        put("threshold", s.threshold)
    }

    private fun decodeSensor(obj: JsonObject?): AutomationSensorTrigger? {
        if (obj == null) return null
        val endpointId = (obj["endpointId"] as? JsonPrimitive)?.content?.trim().orEmpty()
        val field = SensorField.fromWire((obj["field"] as? JsonPrimitive)?.content.orEmpty())
            ?: runCatching { SensorField.valueOf((obj["field"] as? JsonPrimitive)?.content.orEmpty()) }.getOrNull()
        val op = runCatching { SensorCompareOp.valueOf((obj["operator"] as? JsonPrimitive)?.content.orEmpty()) }.getOrNull()
        val threshold = (obj["threshold"] as? JsonPrimitive)?.content?.trim().orEmpty()
        if (endpointId.isEmpty() || field == null || op == null || threshold.isEmpty()) return null
        return AutomationSensorTrigger(
            endpointId = endpointId,
            deviceName = (obj["deviceName"] as? JsonPrimitive)?.content.orEmpty(),
            field = field,
            operator = op,
            threshold = threshold,
        )
    }

    private fun encodeConstraint(c: AutomationConstraint): JsonObject = buildJsonObject {
        put("kind", c.kind.name)
        c.timeWindow?.let { tw ->
            put("timeWindow", buildJsonObject {
                put("startHour", tw.startHour)
                put("startMinute", tw.startMinute)
                put("endHour", tw.endHour)
                put("endMinute", tw.endMinute)
            })
        }
        c.weekday?.let { wd ->
            put("weekday", buildJsonObject {
                put("weekdays", buildJsonArray { wd.weekdays.sorted().forEach { add(JsonPrimitive(it)) } })
            })
        }
    }

    private fun encodeCondition(c: AutomationCondition): JsonObject = buildJsonObject {
        put("kind", c.kind.name)
        c.time?.let { put("time", encodeTime(it)) }
        c.timeWindow?.let { tw ->
            put("timeWindow", buildJsonObject {
                put("startHour", tw.startHour)
                put("startMinute", tw.startMinute)
                put("endHour", tw.endHour)
                put("endMinute", tw.endMinute)
            })
        }
        c.weekday?.let { wd ->
            put("weekday", buildJsonObject {
                put("weekdays", buildJsonArray { wd.weekdays.sorted().forEach { add(JsonPrimitive(it)) } })
            })
        }
        c.wifi?.let { put("wifi", encodeWifi(it)) }
        c.bluetooth?.let { put("bluetooth", encodeBluetooth(it)) }
        c.geofence?.let { put("geofence", encodeGeofence(it)) }
        c.sensor?.let { put("sensor", encodeSensor(it)) }
    }

    private fun decodeCondition(obj: JsonObject?): AutomationCondition? {
        if (obj == null) return null
        val kind = runCatching { AutomationConditionKind.valueOf((obj["kind"] as? JsonPrimitive)?.content.orEmpty()) }
            .getOrNull() ?: return null
        return AutomationCondition(
            kind = kind,
            time = decodeTime(obj["time"] as? JsonObject),
            timeWindow = (obj["timeWindow"] as? JsonObject)?.let { tw ->
                AutomationTimeWindowConstraint(
                    startHour = (tw["startHour"] as? JsonPrimitive)?.intOrNull ?: 0,
                    startMinute = (tw["startMinute"] as? JsonPrimitive)?.intOrNull ?: 0,
                    endHour = (tw["endHour"] as? JsonPrimitive)?.intOrNull ?: 23,
                    endMinute = (tw["endMinute"] as? JsonPrimitive)?.intOrNull ?: 59,
                )
            },
            weekday = (obj["weekday"] as? JsonObject)?.let { wd ->
                val days = (wd["weekdays"] as? JsonArray).orEmpty()
                    .mapNotNull { (it as? JsonPrimitive)?.intOrNull }.toSet()
                AutomationWeekdayConstraint(days)
            },
            wifi = decodeWifi(obj["wifi"] as? JsonObject),
            bluetooth = decodeBluetooth(obj["bluetooth"] as? JsonObject),
            geofence = decodeGeofence(obj["geofence"] as? JsonObject),
            sensor = decodeSensor(obj["sensor"] as? JsonObject),
        )
    }

    private fun decodeConstraint(obj: JsonObject?): AutomationConstraint? {
        if (obj == null) return null
        val kind = runCatching { AutomationConstraintKind.valueOf((obj["kind"] as? JsonPrimitive)?.content.orEmpty()) }.getOrNull()
            ?: return null
        return when (kind) {
            AutomationConstraintKind.TIME_WINDOW -> {
                val tw = obj["timeWindow"] as? JsonObject ?: return null
                AutomationConstraint(
                    kind = kind,
                    timeWindow = AutomationTimeWindowConstraint(
                        startHour = (tw["startHour"] as? JsonPrimitive)?.intOrNull ?: 0,
                        startMinute = (tw["startMinute"] as? JsonPrimitive)?.intOrNull ?: 0,
                        endHour = (tw["endHour"] as? JsonPrimitive)?.intOrNull ?: 23,
                        endMinute = (tw["endMinute"] as? JsonPrimitive)?.intOrNull ?: 59,
                    ),
                )
            }
            AutomationConstraintKind.WEEKDAY -> {
                val wd = obj["weekday"] as? JsonObject ?: return null
                val days = (wd["weekdays"] as? JsonArray).orEmpty()
                    .mapNotNull { (it as? JsonPrimitive)?.intOrNull }.toSet()
                AutomationConstraint(kind = kind, weekday = AutomationWeekdayConstraint(days))
            }
        }
    }

    private fun encodeAction(a: AutomationAction): JsonObject = buildJsonObject {
        put("kind", a.kind.name)
        a.device?.let { d ->
            put("device", buildJsonObject {
                put("deviceQuery", d.deviceQuery)
                d.roomName?.let { put("roomName", it) }
                d.power?.let { put("power", it) }
                d.brightness?.let { put("brightness", it) }
                d.colorTempKelvin?.let { put("colorTempKelvin", it) }
                d.color?.let { put("color", it) }
            })
        }
        a.sceneId?.let { put("sceneId", it) }
        a.sceneName?.let { put("sceneName", it) }
        a.speakText?.let { put("speakText", it) }
        a.notifyTitle?.let { put("notifyTitle", it) }
        a.notifyBody?.let { put("notifyBody", it) }
        if (a.kind == AutomationActionKind.DELAY) {
            put("delaySeconds", a.delaySeconds)
            put("delayMinutes", a.delayMinutes)
        }
    }

    private fun decodeAction(obj: JsonObject?): AutomationAction? {
        if (obj == null) return null
        val kind = runCatching { AutomationActionKind.valueOf((obj["kind"] as? JsonPrimitive)?.content.orEmpty()) }.getOrNull()
            ?: return null
        val deviceObj = obj["device"] as? JsonObject
        val device = deviceObj?.let {
            val q = (it["deviceQuery"] as? JsonPrimitive)?.content?.trim().orEmpty()
            if (q.isEmpty()) null else AutomationDeviceAction(
                deviceQuery = q,
                roomName = (it["roomName"] as? JsonPrimitive)?.content?.takeIf { n -> n.isNotBlank() },
                power = (it["power"] as? JsonPrimitive)?.content?.takeIf { p -> p.isNotBlank() },
                brightness = (it["brightness"] as? JsonPrimitive)?.intOrNull,
                colorTempKelvin = (it["colorTempKelvin"] as? JsonPrimitive)?.intOrNull,
                color = (it["color"] as? JsonPrimitive)?.content?.takeIf { c -> c.isNotBlank() },
            )
        }
        return AutomationAction(
            kind = kind,
            device = device,
            sceneId = (obj["sceneId"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() },
            sceneName = (obj["sceneName"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() },
            speakText = (obj["speakText"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() },
            notifyTitle = (obj["notifyTitle"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() },
            notifyBody = (obj["notifyBody"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() },
            delaySeconds = ((obj["delaySeconds"] as? JsonPrimitive)?.intOrNull ?: 0).coerceIn(0, 86_400),
            delayMinutes = ((obj["delayMinutes"] as? JsonPrimitive)?.intOrNull ?: 0).coerceIn(0, 1_440),
        )
    }
}