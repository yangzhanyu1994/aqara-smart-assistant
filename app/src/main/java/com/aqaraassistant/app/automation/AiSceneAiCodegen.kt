package com.aqaraassistant.app.automation

import com.aqaraassistant.app.storage.AiCustomScene
import com.aqaraassistant.app.storage.AiSceneAction
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

data class AiSceneDraft(
    val scene: AiCustomScene?,
    val warnings: List<String>,
    val parseError: String? = null,
)

object AiSceneAiCodegen {

    fun systemPrompt(deviceLines: List<String>): String = buildString {
        appendLine("根据用户自然语言，输出**仅一行** JSON，不要 markdown。")
        appendLine("""格式：{"name":"场景名","description":"可选说明","actions":[{"device_query":"设备","room_name":"房间","action":"on|off","brightness":80,"color_temperature":4500}]}""")
        appendLine("可用设备：")
        deviceLines.take(80).forEach { appendLine(it) }
    }

    fun parseLlmJson(raw: String): AiSceneDraft {
        val trimmed = raw.trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start < 0 || end <= start) return AiSceneDraft(null, emptyList(), "未找到 JSON")
        return try {
            val obj = kotlinx.serialization.json.Json.parseToJsonElement(trimmed.substring(start, end + 1)) as? JsonObject
                ?: return AiSceneDraft(null, emptyList(), "无效 JSON")
            val name = (obj["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
            if (name.isEmpty()) return AiSceneDraft(null, emptyList(), "缺少 name")
            val desc = (obj["description"] as? JsonPrimitive)?.content.orEmpty()
            val actions = parseActions(obj["actions"] as? JsonArray)
            if (actions.isEmpty()) return AiSceneDraft(null, emptyList(), "至少一个动作")
            AiSceneDraft(AiCustomScene(name = name, description = desc, actions = actions), emptyList())
        } catch (e: Exception) {
            AiSceneDraft(null, emptyList(), e.message ?: "解析失败")
        }
    }

    private fun parseActions(arr: JsonArray?): List<AiSceneAction> = arr.orEmpty().mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val q = (obj["device_query"] as? JsonPrimitive)?.content?.trim().orEmpty()
        if (q.isEmpty()) return@mapNotNull null
        AiSceneAction(
            deviceQuery = q,
            roomName = (obj["room_name"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() },
            power = (obj["action"] as? JsonPrimitive)?.content?.trim()?.lowercase()?.takeIf { it == "on" || it == "off" },
            brightness = (obj["brightness"] as? JsonPrimitive)?.intOrNull,
            colorTempKelvin = (obj["color_temperature"] as? JsonPrimitive)?.intOrNull,
            color = (obj["color"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() },
        )
    }
}