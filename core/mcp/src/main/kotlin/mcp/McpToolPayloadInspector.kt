package mcp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 检测 MCP 工具返回体中的业务失败（即使协议层 isError 为 false），同时防御超深嵌套与内嵌 JSON 文本块。 */
object McpToolPayloadInspector {
    private const val MAX_DEPTH = 32
    private val failedStatuses = setOf("failed", "failure", "error", "unauthorized", "forbidden", "rejected", "offline")
    private val successfulCodes = setOf("0", "200", "ok", "success", "20000000")
    private val failureMessageRegex = Regex(
        """(?i)(?:^|\b)(?:ERROR\.[A-Za-z0-9_.-]+|fail(?:ed|ure)?|unauthorized|forbidden|offline|not[_\s]?found)(?:\b|$)|失败|错误|离线|无权限|未授权|未找到""",
    )

    fun indicatesFailure(root: JsonElement): Boolean = walk(root, depth = 0)

    private fun walk(element: JsonElement, depth: Int): Boolean {
        if (depth > MAX_DEPTH) return true
        return when (element) {
            is JsonObject -> nodeIndicatesFailure(element, depth) || element.values.any { walk(it, depth + 1) }
            is JsonArray -> element.any { walk(it, depth + 1) }
            else -> false
        }
    }

    private fun nodeIndicatesFailure(obj: JsonObject, depth: Int): Boolean {
        fun value(key: String) =
            (obj[key] as? JsonPrimitive)?.takeUnless { it == JsonNull }?.content?.lowercase()
        val error = obj["error"]
        if (value("isError") == "true") return true
        if (value("success") == "false") return true
        if (error != null && error != JsonNull && value("error") !in setOf("", "0", "false")) return true
        if (value("status") in failedStatuses) return true
        val nestedCode = (obj["outputs"] as? JsonObject)?.get("code") as? JsonPrimitive
        if (nestedCode?.content?.startsWith("ERROR.", ignoreCase = true) == true) return true
        val code = (obj["code"] ?: obj["errcode"] ?: obj["errorCode"]) as? JsonPrimitive
        if (code != null && code != JsonNull && code.content.lowercase() !in successfulCodes) return true

        // 检查 message / msg 字段是否含明确业务失败文案（避免误杀 "success" / "ok"）
        val msg = (obj["message"] ?: obj["msg"])?.let { (it as? JsonPrimitive)?.takeUnless { p -> p == JsonNull }?.content }
        if (!msg.isNullOrBlank() && failureMessageRegex.containsMatchIn(msg)) return true

        // 解析 content[].text 内嵌 JSON 文本（支持 ```json 围栏）
        if (obj["type"]?.let { (it as? JsonPrimitive)?.content } == "text") {
            val rawText = (obj["text"] as? JsonPrimitive)?.content?.trim().orEmpty()
            val candidateJson = stripCodeFence(rawText)
            if (candidateJson.startsWith("{") || candidateJson.startsWith("[")) {
                val parsed = runCatching { Json.parseToJsonElement(candidateJson) }.getOrNull()
                if (parsed != null && walk(parsed, depth + 1)) return true
            }
        }
        return false
    }

    private fun stripCodeFence(raw: String): String {
        if (!raw.startsWith("```") || !raw.endsWith("```")) return raw
        return raw.substringAfter('\n', "").removeSuffix("```").trim()
    }
}