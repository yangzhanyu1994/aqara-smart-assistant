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
            setOf("deviceid", "endpointid", "did", "subjectid"), setOf("devicename", "subjectname"), "D"),
    }

    enum class Outcome { RECOGNIZED, EMPTY, UNRECOGNIZED, HOME_SELECTION_REQUIRED, SERVICE_ERROR }
    data class Result(val outcome: Outcome, val code: String)

    private val wrappers = setOf(
        "data", "result", "payload", "response", "value", "list", "items", "rows", "records", "results", "output", "outputs"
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
            signals.homeSelection -> Outcome.HOME_SELECTION_REQUIRED
            signals.error -> Outcome.SERVICE_ERROR
            signals.recognized -> Outcome.RECOGNIZED
            signals.malformedList -> Outcome.UNRECOGNIZED
            signals.empty -> Outcome.EMPTY
            else -> Outcome.UNRECOGNIZED
        }
        val resultCode = when {
            signals.homeSelection -> "C"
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
        var malformedList: Boolean = false, var error: Boolean = false, var homeSelection: Boolean = false, var visited: Int = 0)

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
                // Aqara's remote MCP can report an application error inside an otherwise successful RPC.
                if (isHomeSelectionRequired(node)) {
                    seen.homeSelection = true
                    return
                }
                if (nonSuccess(node)) {
                    seen.error = true
                    return
                }
                for ((name, value) in node) {
                    when (normalize(name)) {
                        "outputs" -> if (value is JsonArray && value.firstOrNull() is JsonArray) {
                            readOutputTable(value, kind, seen)
                        } else {
                            visit(value, kind, depth + 1, categoryList, seen)
                        }
                        in kind.listNames -> visit(value, kind, depth + 1, true, seen)
                        in wrappers -> visit(value, kind, depth + 1, categoryList, seen)
                    }
                }
            }
            is JsonPrimitive -> if (node.isString) parse(node.content)?.let { visit(it, kind, depth + 1, categoryList, seen) }
        }
    }

    private fun isHomeSelectionRequired(node: JsonObject): Boolean {
        val upstream = node["outputs"] as? JsonObject
        val code = (node["code"] ?: upstream?.get("code")) as? JsonPrimitive
        return code?.content == "ERROR.MultiHomesNeedChoice"
    }

    /**
     * Observed Aqara MCP outputs table: row 0 contains public column labels, then data rows.
     * Require category-specific ID/name labels. Never return any cells to diagnostic UI.
     */
    private fun readOutputTable(table: JsonArray, kind: Kind, seen: Signals) {
        val header = table.firstOrNull() as? JsonArray ?: return
        if (header.size !in 2..64 || table.size > 10_001) {
            seen.malformedList = true
            return
        }
        val labels = header.map { (it as? JsonPrimitive)?.takeIf { value -> value.isString }?.content }
        val idColumns = labels.indices.filter { index -> labels[index]?.let { normalize(it) in kind.ids } == true }
        val nameColumns = labels.indices.filter { index -> labels[index]?.let { normalize(it) in kind.names } == true }
        if (idColumns.size != 1 || nameColumns.size != 1) {
            seen.malformedList = true
            return
        }
        if (table.size == 1) {
            seen.empty = true
            return
        }
        val idColumn = idColumns.single()
        val nameColumn = nameColumns.single()
        if (table.drop(1).all { raw ->
            val row = raw as? JsonArray ?: return@all false
            val id = row.getOrNull(idColumn) as? JsonPrimitive
            val name = row.getOrNull(nameColumn) as? JsonPrimitive
            id != null && id != JsonNull && id.content.isNotBlank() &&
                (id.isString || id.content.toLongOrNull() != null) &&
                name != null && name.isString && name.content.isNotBlank()
        }) {
            seen.recognized = true
        } else {
            seen.malformedList = true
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
        val nestedError = standard["outputs"] as? JsonObject
        val nestedCode = nestedError?.get("code") as? JsonPrimitive
        if (nestedCode?.content?.startsWith("ERROR.", ignoreCase = true) == true) return true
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
