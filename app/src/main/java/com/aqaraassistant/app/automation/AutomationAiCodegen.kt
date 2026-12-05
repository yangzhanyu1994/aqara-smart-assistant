package com.aqaraassistant.app.automation

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import mcp.AqaraCatalogScene

data class AutomationAiDraft(
    val rule: LocalAutomationRule?,
    val warnings: List<String>,
    val parseError: String? = null,
)

data class DeviceResolveHint(
    val endpointId: String,
    val displayName: String,
    val roomName: String,
    val deviceType: String,
)

object AutomationAiCodegen {

    fun systemPrompt(
        devices: List<DeviceResolveHint>,
        scenes: List<AqaraCatalogScene>,
        allowedTriggers: Set<AutomationTriggerKind> = AutomationTriggerKind.entries.toSet(),
    ): String = buildString {
        appendLine("你是智能家居自动化规则生成器。根据用户的自然语言，输出**仅一行**合法 JSON，不要 markdown。")
        appendLine("JSON 结构：")
        appendLine("""{"name":"规则名","trigger":{"kind":"TIME|BLUETOOTH|WIFI|GEOFENCE|AQARA_SENSOR",...},"constraints":[],"actions":[{"kind":"DEVICE_CONTROL|RUN_SCENE|SPEAK|NOTIFY",...}],"cooldownSeconds":60}""")
        appendLine("允许的 trigger.kind：${allowedTriggers.joinToString()}")
        appendLine("trigger 字段：")
        if (AutomationTriggerKind.TIME in allowedTriggers) {
            appendLine("""- TIME: "time":{"hour":8,"minute":0,"weekdays":[1,2,3,4,5]} 空 weekdays 表示每天""")
        }
        if (AutomationTriggerKind.BLUETOOTH in allowedTriggers) {
            appendLine("""- BLUETOOTH: "bluetooth":{"deviceAddress":"MAC或留空","displayName":"车载蓝牙","onConnect":true}""")
        }
        if (AutomationTriggerKind.WIFI in allowedTriggers) {
            appendLine("""- WIFI: "wifi":{"ssid":"名称","onConnect":true}""")
        }
        if (AutomationTriggerKind.GEOFENCE in allowedTriggers) {
            appendLine("""- GEOFENCE: "geofence":{"latitude":0,"longitude":0,"radiusMeters":200,"onEnter":true}""")
        }
        if (AutomationTriggerKind.AQARA_SENSOR in allowedTriggers) {
            appendLine("""- AQARA_SENSOR: "sensor":{"endpointId":"","deviceName":"客厅温湿度","field":"TEMPERATURE","operator":"GT","threshold":"28"}""")
        }
        appendLine("actions：DEVICE_CONTROL 用 device:{deviceQuery,roomName,power,brightness}；RUN_SCENE 用 sceneName；SPEAK 用 speakText；NOTIFY 用 notifyTitle/notifyBody。")
        appendLine("可用设备（deviceName/room 用于匹配，endpointId 填真实 id）：")
        devices.take(80).forEach { d ->
            appendLine("- id=${d.endpointId} name=${d.displayName} room=${d.roomName} type=${d.deviceType}")
        }
        appendLine("可用场景：")
        scenes.take(40).forEach { s ->
            appendLine("- id=${s.id} name=${s.name}")
        }
        appendLine("匹配不到设备或场景时仍输出规则，但 deviceName/sceneName 用用户原文，endpointId/sceneId 可留空。")
    }

    fun parseLlmJson(raw: String): AutomationAiDraft {
        val trimmed = raw.trim()
        val jsonStart = trimmed.indexOf('{')
        val jsonEnd = trimmed.lastIndexOf('}')
        if (jsonStart < 0 || jsonEnd <= jsonStart) {
            return AutomationAiDraft(null, emptyList(), "未找到 JSON 对象")
        }
        val slice = trimmed.substring(jsonStart, jsonEnd + 1)
        return try {
            val obj = kotlinx.serialization.json.Json.parseToJsonElement(slice) as? JsonObject
                ?: return AutomationAiDraft(null, emptyList(), "JSON 根不是对象")
            draftFromObject(obj)
        } catch (e: Exception) {
            AutomationAiDraft(null, emptyList(), e.message ?: "解析失败")
        }
    }

    private fun draftFromObject(obj: JsonObject): AutomationAiDraft {
        val warnings = mutableListOf<String>()
        val sensor = obj["trigger"] as? JsonObject
        val triggerKind = (sensor?.get("kind") as? JsonPrimitive)?.content.orEmpty()
        if (triggerKind == AutomationTriggerKind.AQARA_SENSOR.name) {
            val s = sensor?.get("sensor") as? JsonObject ?: sensor
            if ((s?.get("endpointId") as? JsonPrimitive)?.content.isNullOrBlank()) {
                warnings += "传感器 endpointId 未匹配，请编辑确认"
            }
        }
        if (triggerKind == AutomationTriggerKind.BLUETOOTH.name) {
            val b = sensor?.get("bluetooth") as? JsonObject
            val addr = (b?.get("deviceAddress") as? JsonPrimitive)?.content.orEmpty()
            val name = (b?.get("displayName") as? JsonPrimitive)?.content.orEmpty()
            if (addr.isBlank() && name.isBlank()) warnings += "蓝牙设备未指定，请在编辑页选择"
        }
        val merged = buildJsonObject {
            obj.forEach { (k, v) -> put(k, v) }
            if (!obj.containsKey("enabled")) put("enabled", JsonPrimitive(true))
            if (!obj.containsKey("cooldownSeconds")) put("cooldownSeconds", JsonPrimitive(60))
            if (!obj.containsKey("constraints")) put("constraints", JsonArray(emptyList()))
        }
        val rule = AutomationJsonCodec.decodeRule(merged)
            ?: return AutomationAiDraft(null, warnings, "规则 JSON 无效")
        return AutomationAiDraft(rule, warnings)
    }

    fun resolveDeviceEndpoint(
        hints: List<DeviceResolveHint>,
        query: String,
        room: String?,
    ): String? {
        val q = query.trim()
        val r = room?.trim().orEmpty()
        val candidates = hints.filter { h ->
            (r.isEmpty() || h.roomName.contains(r, true)) &&
                (h.displayName.contains(q, true) || q.contains(h.displayName, true) ||
                    h.endpointId.contains(q, true))
        }
        return candidates.firstOrNull()?.endpointId
    }

    fun resolveSceneId(scenes: List<AqaraCatalogScene>, name: String): String? {
        val n = name.trim()
        val exact = scenes.indexOfFirst { it.name.equals(n, true) }
        if (exact >= 0) return "scene-$exact"
        val fuzzy = scenes.indexOfFirst { it.name.contains(n, true) || n.contains(it.name, true) }
        return if (fuzzy >= 0) "scene-$fuzzy" else null
    }
}