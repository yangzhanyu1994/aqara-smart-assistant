package mcp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Local recognition only. Results never contain user data, field names or counts. */
object AqaraReadReply {
    enum class Kind(
        internal val listNames: Set<String>,
        internal val ids: Set<String>,
        internal val names: Set<String>,
        internal val prefix: String,
    ) {
        HOME(setOf("homes", "homelist", "homeinfos", "homedata", "families", "familylist"),
            setOf("homeid", "familyid"), setOf("homename", "familyname"), "H"),
        ROOM(setOf("positions", "positionlist", "rooms", "roomlist", "positioninfos", "roominfos", "spaces"),
            setOf("positionid", "roomid", "spaceid"), setOf("positionname", "roomname", "spacename"), "R"),
        DEVICE(setOf("devices", "devicelist", "deviceinfos", "devicedata"),
            setOf("deviceid", "did", "subjectid"), setOf("devicename", "subjectname"), "D"),
    }

    enum class Outcome { RECOGNIZED, EMPTY, UNRECOGNIZED, SERVICE_ERROR }
    data class Result(val outcome: Outcome, val code: String)

    private val wrappers = setOf(
        "data", "result", "payload", "response", "value", "list", "items", "rows", "records", "results", "output"
    )
    private val successfulCodes = setOf("0", "200", "ok", "success")
    private val genericIds = setOf("id", "identifier")
    private val genericNames = setOf("name", "displayname")
    private const val maxText = 512_000
    private const val maxDepth = 10

    fun recognize(source: String, kind: Kind): Result {
        val envelope = parse(source) as? JsonObject ?: return result(kind, Outcome.UNRECOGNIZED, "X", "N")
        if (nonSuccess(envelope, protocol = true)) return result(kind, Outcome.SERVICE_ERROR, "X", "E")
        val structured = envelope["structuredContent"]?.takeUnless { it == JsonNull }
        val blocks = (envelope["content"] as? JsonArray).orEmpty().take(24)
        val texts = blocks.mapNotNull { node ->
            val block = node as? JsonObject ?: return@mapNotNull null
            if ((block["type"] as? JsonPrimitive)?.content != "text") return@mapNotNull null
            (block["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        }
        val carrier = when {
            structured != null && texts.isNotEmpty() -> "ST"
            structured != null -> "S"
            texts.isNotEmpty() -> "T"
            else -> "X"
        }
        val roots = buildList {
            structured?.let(::add)
            texts.mapNotNull(::parse).forEach(::add)
        }
        val signals = Signals()
        for (root in roots) visit(root, kind, 0, false, signals)
        val outcome = when {
            signals.error -> Outcome.SERVICE_ERROR
            signals.recognized -> Outcome.RECOGNIZED
            signals.malformedList -> Outcome.UNRECOGNIZED
            signals.empty -> Outcome.EMPTY
            else -> Outcome.UNRECOGNIZED
        }
        val resultCode = when {
            signals.error -> "E"
            signals.recognized -> "L"
            signals.malformedList -> "A"
            signals.empty -> "0"
            roots.isNotEmpty() -> "J"
            texts.isNotEmpty() -> "P"
            else -> "N"
        }
        return result(kind, outcome, carrier, resultCode)
    }

    private class Signals(var recognized: Boolean = false, var empty: Boolean = false,
        var malformedList: Boolean = false, var error: Boolean = false, var visited: Int = 0)

    private fun visit(node: JsonElement, kind: Kind, depth: Int, categoryList: Boolean, seen: Signals) {
        if (depth > maxDepth || ++seen.visited > 256) return
        when (node) {
            is JsonArray -> {
                if (node.isEmpty()) {
                    seen.empty = true
                } else if (node.size <= 10_000 && node.all { isRow(it, kind, categoryList) }) {
                    seen.recognized = true
                } else {
                    seen.malformedList = true
                }
            }
            is JsonObject -> {
                if (nonSuccess(node)) {
                    seen.error = true
                    return
                }
                for ((name, value) in node) {
                    when (normalize(name)) {
                        in kind.listNames -> visit(value, kind, depth + 1, true, seen)
                        in wrappers -> visit(value, kind, depth + 1, categoryList, seen)
                    }
                }
            }
            is JsonPrimitive -> if (node.isString) parse(node.content)?.let { visit(it, kind, depth + 1, categoryList, seen) }
        }
    }

    private fun isRow(node: JsonElement, kind: Kind, categoryList: Boolean): Boolean {
        val row = node as? JsonObject ?: return false
        val pairs = row.entries.groupBy { normalize(it.key) }
        fun validId(keys: Set<String>) = keys.any { key ->
            pairs[key].orEmpty().any { (_, raw) ->
                val value = raw as? JsonPrimitive
                value != null && value != JsonNull && value.content.isNotBlank() &&
                    (value.isString || value.content.toLongOrNull() != null)
            }
        }
        fun validName(keys: Set<String>) = keys.any { key ->
            pairs[key].orEmpty().any { (_, raw) ->
                val value = raw as? JsonPrimitive
                value != null && value.isString && value.content.isNotBlank()
            }
        }
        val typedId = validId(kind.ids)
        val typedName = validName(kind.names)
        // Generic id+name alone requires a category-specific enclosing list.
        return (typedId || (categoryList || typedName) && validId(genericIds)) &&
            (typedName || (categoryList || typedId) && validName(genericNames))
    }

    private fun nonSuccess(node: JsonObject, protocol: Boolean = false): Boolean {
        if ((node["isError"] as? JsonPrimitive)?.content == "true") return true
        if (protocol) return false
        val standard = node.entries.associate { normalize(it.key) to it.value }
        if ((standard["success"] as? JsonPrimitive)?.content == "false") return true
        val error = standard["error"]
        if (error is JsonObject || (error as? JsonPrimitive)?.let { it != JsonNull && it.content.isNotBlank() && it.content !in setOf("false", "0") } == true) return true
        val status = (standard["status"] as? JsonPrimitive)?.content?.lowercase()
        if (status in setOf("failed", "failure", "error", "unauthorized", "forbidden")) return true
        val code = (standard["code"] ?: standard["errcode"] ?: standard["errorcode"]) as? JsonPrimitive
        return code != null && code != JsonNull && code.content.lowercase() !in successfulCodes
    }

    /** Limit nesting before invoking the JSON parser, including for embedded text blocks. */
    private fun parse(input: String): JsonElement? {
        if (input.length > maxText) return null
        val trimmed = input.trim()
        val value = if (trimmed.startsWith("```") && trimmed.endsWith("```")) {
            val newline = trimmed.indexOf('\n')
            if (newline < 3 || newline >= trimmed.length - 3) return null
            val tag = trimmed.substring(3, newline).trim()
            if (tag.isNotEmpty() && !tag.equals("json", ignoreCase = true)) return null
            trimmed.substring(newline + 1, trimmed.length - 3).trim()
        } else trimmed
        if (value.firstOrNull() !in listOf('{', '[', '"')) return null
        var depth = 0
        var quoted = false
        var escaped = false
        for (ch in value) {
            if (escaped) {
                escaped = false
            } else if (quoted && ch == '\\') {
                escaped = true
            } else if (ch == '"') {
                quoted = !quoted
            } else if (!quoted) {
                if (ch == '{' || ch == '[') depth++
                if (ch == '}' || ch == ']') depth--
                if (depth !in 0..64) return null
            }
        }
        if (quoted || depth != 0) return null
        return try { Json.parseToJsonElement(value) } catch (_: IllegalArgumentException) { null }
    }

    private fun normalize(value: String): String = value.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }

    private fun result(kind: Kind, outcome: Outcome, source: String, structure: String) =
        Result(outcome, "${kind.prefix}-$source-$structure")
}
