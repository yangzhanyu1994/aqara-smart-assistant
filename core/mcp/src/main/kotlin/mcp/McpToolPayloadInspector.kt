package mcp

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Detects Aqara-style business failures inside MCP tool payloads (protocol isError may still be false). */
object McpToolPayloadInspector {
    private val failedStatuses = setOf("failed", "failure", "error", "unauthorized", "forbidden")
    private val successfulCodes = setOf("0", "200", "ok", "success", "20000000")

    fun indicatesFailure(root: JsonElement): Boolean = walk(root)

    private fun walk(element: JsonElement): Boolean = when (element) {
        is JsonObject -> nodeIndicatesFailure(element) || element.values.any { walk(it) }
        is JsonArray -> element.any { walk(it) }
        else -> false
    }

    private fun nodeIndicatesFailure(obj: JsonObject): Boolean {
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
        return code != null && code != JsonNull && code.content.lowercase() !in successfulCodes
    }
}