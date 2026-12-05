package com.aqaraassistant.app.storage

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.util.UUID

data class AiSceneAction(
    val deviceQuery: String,
    val roomName: String? = null,
    val power: String? = null,
    val brightness: Int? = null,
    val colorTempKelvin: Int? = null,
    val color: String? = null,
    val delayMinutes: Int = 0,
) {
    fun summary(): String {
        val target = listOfNotNull(roomName?.takeIf { it.isNotBlank() }, deviceQuery).joinToString("")
        val ops = buildList {
            when (power?.lowercase()) {
                "on" -> add("开启")
                "off" -> add("关闭")
            }
            brightness?.let { add("亮度${it}%") }
            colorTempKelvin?.let { add("色温${it}K") }
            color?.takeIf { it.isNotBlank() }?.let { add("颜色$it") }
        }.joinToString("·")
        val prefix = if (delayMinutes > 0) "${delayMinutes}分钟后 " else ""
        return "$prefix$target $ops".trim()
    }
}

data class AiCustomScene(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val description: String = "",
    val actions: List<AiSceneAction> = emptyList(),
)

data class AiAutomationRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val timeHHmm: String,
    val repeatDaily: Boolean = true,
    val enabled: Boolean = true,
    val wakeUpMessage: String? = null,
    val actions: List<AiSceneAction> = emptyList(),
    val lastTriggeredDate: String? = null,
)

/** Local JSON persistence for AI-created smart-home scenes and scheduled automations. */
class AiAutomationStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun scenes(): List<AiCustomScene> {
        val raw = prefs.getString(KEY_SCENES, null) ?: return emptyList()
        return try {
            val arr = Json.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
            arr.mapNotNull { decodeScene(it as? JsonObject ?: return@mapNotNull null) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun upsertScene(scene: AiCustomScene): List<AiCustomScene> {
        val current = scenes().filterNot { it.id == scene.id || it.name.equals(scene.name, ignoreCase = true) }
        val updated = listOf(scene) + current
        val encoded = buildJsonArray { updated.forEach { add(encodeScene(it)) } }.toString()
        prefs.edit().putString(KEY_SCENES, encoded).apply()
        return updated
    }

    fun deleteScene(id: String): List<AiCustomScene> {
        val updated = scenes().filterNot { it.id == id }
        val encoded = buildJsonArray { updated.forEach { add(encodeScene(it)) } }.toString()
        prefs.edit().putString(KEY_SCENES, encoded).apply()
        return updated
    }

    fun automations(): List<AiAutomationRule> {
        val raw = prefs.getString(KEY_AUTOMATIONS, null) ?: return emptyList()
        return try {
            val arr = Json.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
            arr.mapNotNull { decodeAutomation(it as? JsonObject ?: return@mapNotNull null) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun upsertAutomation(rule: AiAutomationRule): List<AiAutomationRule> {
        val current = automations().filterNot {
            it.id == rule.id || (it.name.equals(rule.name, ignoreCase = true) && it.timeHHmm == rule.timeHHmm)
        }
        val updated = listOf(rule) + current
        saveAutomations(updated)
        return updated
    }

    fun toggleAutomation(id: String, enabled: Boolean): List<AiAutomationRule> {
        val updated = automations().map { if (it.id == id) it.copy(enabled = enabled) else it }
        saveAutomations(updated)
        return updated
    }

    fun markAutomationTriggered(id: String, dateIso: String): List<AiAutomationRule> {
        val updated = automations().map { rule ->
            if (rule.id == id) {
                rule.copy(
                    lastTriggeredDate = dateIso,
                    enabled = if (rule.repeatDaily) rule.enabled else false,
                )
            } else rule
        }
        saveAutomations(updated)
        return updated
    }

    fun deleteAutomation(id: String): List<AiAutomationRule> {
        val updated = automations().filterNot { it.id == id }
        saveAutomations(updated)
        return updated
    }

    private fun saveAutomations(list: List<AiAutomationRule>) {
        val encoded = buildJsonArray { list.forEach { add(encodeAutomation(it)) } }.toString()
        prefs.edit().putString(KEY_AUTOMATIONS, encoded).apply()
    }

    private fun encodeAction(a: AiSceneAction): JsonObject = buildJsonObject {
        put("deviceQuery", a.deviceQuery)
        a.roomName?.let { put("roomName", it) }
        a.power?.let { put("power", it) }
        a.brightness?.let { put("brightness", it) }
        a.colorTempKelvin?.let { put("colorTempKelvin", it) }
        a.color?.let { put("color", it) }
        put("delayMinutes", a.delayMinutes)
    }

    private fun decodeAction(obj: JsonObject): AiSceneAction? {
        val q = (obj["deviceQuery"] as? JsonPrimitive)?.content?.trim().orEmpty()
        if (q.isEmpty()) return null
        return AiSceneAction(
            deviceQuery = q,
            roomName = (obj["roomName"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() },
            power = (obj["power"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() },
            brightness = (obj["brightness"] as? JsonPrimitive)?.intOrNull,
            colorTempKelvin = (obj["colorTempKelvin"] as? JsonPrimitive)?.intOrNull,
            color = (obj["color"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() },
            delayMinutes = (obj["delayMinutes"] as? JsonPrimitive)?.intOrNull ?: 0,
        )
    }

    private fun encodeScene(s: AiCustomScene): JsonObject = buildJsonObject {
        put("id", s.id)
        put("name", s.name)
        put("description", s.description)
        put("actions", buildJsonArray { s.actions.forEach { add(encodeAction(it)) } })
    }

    private fun decodeScene(obj: JsonObject): AiCustomScene? {
        val name = (obj["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
        if (name.isEmpty()) return null
        val id = (obj["id"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val desc = (obj["description"] as? JsonPrimitive)?.content.orEmpty()
        val actions = (obj["actions"] as? JsonArray).orEmpty().mapNotNull { decodeAction(it as? JsonObject ?: return@mapNotNull null) }
        return AiCustomScene(id, name, desc, actions)
    }

    private fun encodeAutomation(r: AiAutomationRule): JsonObject = buildJsonObject {
        put("id", r.id)
        put("name", r.name)
        put("timeHHmm", r.timeHHmm)
        put("repeatDaily", r.repeatDaily)
        put("enabled", r.enabled)
        r.wakeUpMessage?.let { put("wakeUpMessage", it) }
        r.lastTriggeredDate?.let { put("lastTriggeredDate", it) }
        put("actions", buildJsonArray { r.actions.forEach { add(encodeAction(it)) } })
    }

    private fun decodeAutomation(obj: JsonObject): AiAutomationRule? {
        val name = (obj["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
        val time = (obj["timeHHmm"] as? JsonPrimitive)?.content?.trim().orEmpty()
        if (name.isEmpty() || time.isEmpty()) return null
        val id = (obj["id"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val actions = (obj["actions"] as? JsonArray).orEmpty().mapNotNull { decodeAction(it as? JsonObject ?: return@mapNotNull null) }
        return AiAutomationRule(
            id = id,
            name = name,
            timeHHmm = time,
            repeatDaily = (obj["repeatDaily"] as? JsonPrimitive)?.booleanOrNull ?: true,
            enabled = (obj["enabled"] as? JsonPrimitive)?.booleanOrNull ?: true,
            wakeUpMessage = (obj["wakeUpMessage"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() },
            actions = actions,
            lastTriggeredDate = (obj["lastTriggeredDate"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() },
        )
    }

    private companion object {
        const val PREFS_NAME = "aqara_ai_automations"
        const val KEY_SCENES = "ai_custom_scenes_v1"
        const val KEY_AUTOMATIONS = "ai_automations_v1"
    }
}
