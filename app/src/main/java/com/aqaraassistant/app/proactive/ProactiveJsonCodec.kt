package com.aqaraassistant.app.proactive

import com.aqaraassistant.app.storage.AiSceneAction
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

object ProactiveJsonCodec {

    fun encodeLogs(entries: List<ProactiveOperationLogEntry>): String =
        buildJsonArray { entries.forEach { add(encodeLog(it)) } }.toString()

    fun decodeLogs(raw: String): List<ProactiveOperationLogEntry> {
        val arr = kotlinx.serialization.json.Json.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { decodeLog(it as? JsonObject ?: return@mapNotNull null) }
    }

    fun encodeRecommendations(items: List<ProactiveRecommendation>): String =
        buildJsonArray { items.forEach { add(encodeRecommendation(it)) } }.toString()

    fun decodeRecommendations(raw: String): List<ProactiveRecommendation> {
        val arr = kotlinx.serialization.json.Json.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { decodeRecommendation(it as? JsonObject ?: return@mapNotNull null) }
    }

    private fun encodeLog(e: ProactiveOperationLogEntry): JsonObject = buildJsonObject {
        put("id", e.id)
        put("atMs", e.atMs)
        put("weekday", e.weekday)
        put("minuteOfDay", e.minuteOfDay)
        put("kind", e.kind.name)
        put("actionKey", e.actionKey)
        e.deviceAction?.let { put("deviceAction", encodeDeviceAction(it)) }
        e.sceneId?.let { put("sceneId", it) }
        e.sceneName?.let { put("sceneName", it) }
        put("context", encodeContext(e.context))
    }

    private fun decodeLog(obj: JsonObject): ProactiveOperationLogEntry? {
        val kind = (obj["kind"] as? JsonPrimitive)?.content ?: return null
        return ProactiveOperationLogEntry(
            id = (obj["id"] as? JsonPrimitive)?.content.orEmpty(),
            atMs = (obj["atMs"] as? JsonPrimitive)?.longOrNull ?: System.currentTimeMillis(),
            weekday = (obj["weekday"] as? JsonPrimitive)?.intOrNull ?: 1,
            minuteOfDay = (obj["minuteOfDay"] as? JsonPrimitive)?.intOrNull ?: 0,
            kind = runCatching { ProactiveOperationKind.valueOf(kind) }.getOrNull() ?: return null,
            actionKey = (obj["actionKey"] as? JsonPrimitive)?.content.orEmpty(),
            deviceAction = decodeDeviceAction(obj["deviceAction"] as? JsonObject),
            sceneId = (obj["sceneId"] as? JsonPrimitive)?.content,
            sceneName = (obj["sceneName"] as? JsonPrimitive)?.content,
            context = decodeContext(obj["context"] as? JsonObject),
        )
    }

    private fun encodeRecommendation(r: ProactiveRecommendation): JsonObject = buildJsonObject {
        put("id", r.id)
        put("patternKey", r.patternKey)
        put("title", r.title)
        put("body", r.body)
        put("confidence", r.confidence.toDouble())
        put("triggerKind", r.triggerKind.name)
        put("action", encodeProposedAction(r.action))
        put("typicalHour", r.typicalHour)
        put("typicalMinute", r.typicalMinute)
        put("weekdays", buildJsonArray { r.weekdays.forEach { add(JsonPrimitive(it)) } })
        r.contextWifi?.let { put("contextWifi", it) }
        r.contextBluetooth?.let { put("contextBluetooth", it) }
        put("createdAtMs", r.createdAtMs)
    }

    private fun decodeRecommendation(obj: JsonObject): ProactiveRecommendation? {
        val trigger = (obj["triggerKind"] as? JsonPrimitive)?.content ?: return null
        val action = decodeProposedAction(obj["action"] as? JsonObject) ?: return null
        return ProactiveRecommendation(
            id = (obj["id"] as? JsonPrimitive)?.content.orEmpty(),
            patternKey = (obj["patternKey"] as? JsonPrimitive)?.content.orEmpty(),
            title = (obj["title"] as? JsonPrimitive)?.content.orEmpty(),
            body = (obj["body"] as? JsonPrimitive)?.content.orEmpty(),
            confidence = ((obj["confidence"] as? JsonPrimitive)?.content?.toFloatOrNull() ?: 0.5f),
            triggerKind = runCatching { ProactiveTriggerKind.valueOf(trigger) }.getOrNull() ?: return null,
            action = action,
            typicalHour = (obj["typicalHour"] as? JsonPrimitive)?.intOrNull ?: 0,
            typicalMinute = (obj["typicalMinute"] as? JsonPrimitive)?.intOrNull ?: 0,
            weekdays = (obj["weekdays"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }?.toSet()
                .orEmpty(),
            contextWifi = (obj["contextWifi"] as? JsonPrimitive)?.content,
            contextBluetooth = (obj["contextBluetooth"] as? JsonPrimitive)?.content,
            createdAtMs = (obj["createdAtMs"] as? JsonPrimitive)?.longOrNull ?: System.currentTimeMillis(),
        )
    }

    private fun encodeProposedAction(a: ProactiveProposedAction): JsonObject = buildJsonObject {
        put("kind", a.kind.name)
        a.deviceAction?.let { put("deviceAction", encodeDeviceAction(it)) }
        a.sceneId?.let { put("sceneId", it) }
        a.sceneName?.let { put("sceneName", it) }
    }

    private fun decodeProposedAction(obj: JsonObject?): ProactiveProposedAction? {
        if (obj == null) return null
        val kind = (obj["kind"] as? JsonPrimitive)?.content ?: return null
        return ProactiveProposedAction(
            kind = runCatching { ProactiveOperationKind.valueOf(kind) }.getOrNull() ?: return null,
            deviceAction = decodeDeviceAction(obj["deviceAction"] as? JsonObject),
            sceneId = (obj["sceneId"] as? JsonPrimitive)?.content,
            sceneName = (obj["sceneName"] as? JsonPrimitive)?.content,
        )
    }

    private fun encodeDeviceAction(a: AiSceneAction): JsonObject = buildJsonObject {
        put("deviceQuery", a.deviceQuery)
        a.roomName?.let { put("roomName", it) }
        a.power?.let { put("power", it) }
        a.brightness?.let { put("brightness", it) }
        a.colorTempKelvin?.let { put("colorTempKelvin", it) }
        a.color?.let { put("color", it) }
        put("delayMinutes", a.delayMinutes)
    }

    private fun decodeDeviceAction(obj: JsonObject?): AiSceneAction? {
        if (obj == null) return null
        val q = (obj["deviceQuery"] as? JsonPrimitive)?.content ?: return null
        return AiSceneAction(
            deviceQuery = q,
            roomName = (obj["roomName"] as? JsonPrimitive)?.content,
            power = (obj["power"] as? JsonPrimitive)?.content,
            brightness = (obj["brightness"] as? JsonPrimitive)?.intOrNull,
            colorTempKelvin = (obj["colorTempKelvin"] as? JsonPrimitive)?.intOrNull,
            color = (obj["color"] as? JsonPrimitive)?.content,
            delayMinutes = (obj["delayMinutes"] as? JsonPrimitive)?.intOrNull ?: 0,
        )
    }

    private fun encodeContext(c: ProactiveContextSnapshot): JsonObject = buildJsonObject {
        c.wifiSsid?.let { put("wifiSsid", it) }
        c.bluetoothAddress?.let { put("bluetoothAddress", it) }
        c.bluetoothName?.let { put("bluetoothName", it) }
        c.locationLabel?.let { put("locationLabel", it) }
    }

    private fun decodeContext(obj: JsonObject?): ProactiveContextSnapshot {
        if (obj == null) return ProactiveContextSnapshot()
        return ProactiveContextSnapshot(
            wifiSsid = (obj["wifiSsid"] as? JsonPrimitive)?.content,
            bluetoothAddress = (obj["bluetoothAddress"] as? JsonPrimitive)?.content,
            bluetoothName = (obj["bluetoothName"] as? JsonPrimitive)?.content,
            locationLabel = (obj["locationLabel"] as? JsonPrimitive)?.content,
        )
    }
}