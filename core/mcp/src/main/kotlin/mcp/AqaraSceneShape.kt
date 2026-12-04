package mcp

import host.ToolId
import host.ToolResult
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

/** Fixed codes only: no device or scene IDs, raw keys, values, tool errors or list sizes. */
enum class SceneReplyShape { TABLE, ARRAY, OBJECT, UNRECOGNIZED, UNAVAILABLE }
enum class SceneShapeField { SCENE_ID, SCENE_NAME, POSITION_ID, DEVICE_ID }
data class AqaraSceneShape(val shape: SceneReplyShape, val knownFields: Set<SceneShapeField> = emptySet())

/** Read-only schema probe, not a scene parser, launch capability or automatic observer. */
class AqaraSceneShapeProbe(factory: McpSessionFactory, credentials: McpCredentialProvider) {
    private val inquiry = ToolId(AqaraMcp.serverId, "scene_base_inquiry")
    private val empty = JsonObject(emptyMap())
    private val runtime = McpRuntime(factory, credentials, McpAuthorization { id, args ->
        id == inquiry && args == empty
    }, timeoutMillis = 10_000).apply { register(AqaraMcp.config()) }

    suspend fun read(): AqaraSceneShape = try {
        when (val result = runtime.invoke(inquiry, "{}")) {
            is ToolResult.Success -> inspectAqaraSceneShape(result.contentJson)
            else -> AqaraSceneShape(SceneReplyShape.UNAVAILABLE)
        }
    } finally {
        withContext(NonCancellable) { runtime.unregister(AqaraMcp.serverId) }
    }
}

private val labels = mapOf(
    "sceneid" to SceneShapeField.SCENE_ID, "scenename" to SceneShapeField.SCENE_NAME,
    "positionid" to SceneShapeField.POSITION_ID, "deviceid" to SceneShapeField.DEVICE_ID,
)

internal fun inspectAqaraSceneShape(raw: String): AqaraSceneShape {
    val unrecognized = AqaraSceneShape(SceneReplyShape.UNRECOGNIZED)
    val outer = parseShapeJson(raw) as? JsonObject ?: return unrecognized
    val carriers = buildList {
        add(outer)
        (outer["structuredContent"] as? JsonObject)?.let(::add)
        val content = outer["content"] as? JsonArray
        if (content != null && content.size <= 16) for (block in content) {
            val item = block as? JsonObject ?: continue
            if ((item["type"] as? JsonPrimitive)?.content != "text") continue
            val text = (item["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim() ?: continue
            val payload = if (text.startsWith("```json\n") && text.endsWith("```"))
                text.removePrefix("```json\n").removeSuffix("```").trim() else text
            (parseShapeJson(payload) as? JsonObject)?.let(::add)
        }
    }
    // Project only recognized wrappers, never infer a schema from a row value.
    val observed = carriers.mapNotNull { item ->
        val payload = (item["result"] as? JsonObject) ?: item
        val outputs = payload["outputs"] ?: return@mapNotNull null
        when (outputs) {
            is JsonArray -> {
                val header = outputs.firstOrNull() as? JsonArray
                if (header != null && header.size in 2..32 && header.all { it is JsonPrimitive && it.isString }) {
                    val known = header.mapNotNull {
                        val key = (it as JsonPrimitive).content
                        if (key.length > 40) null else labels[key.lowercase().filter(Char::isLetterOrDigit)]
                    }.toSet()
                    AqaraSceneShape(SceneReplyShape.TABLE, known)
                } else AqaraSceneShape(SceneReplyShape.ARRAY)
            }
            is JsonObject -> AqaraSceneShape(SceneReplyShape.OBJECT)
            else -> unrecognized
        }
    }.distinct()
    return observed.singleOrNull() ?: unrecognized
}

// Bound size and nesting before decoding provider input, including text envelopes.
private fun parseShapeJson(raw: String): JsonElement? {
    if (raw.length > 96_000) return null
    var depth = 0
    var quoted = false
    var escape = false
    for (ch in raw) {
        if (escape) escape = false
        else if (quoted && ch == '\\') escape = true
        else if (ch == '"') quoted = !quoted
        else if (!quoted) {
            if (ch == '[' || ch == '{') depth++
            if (ch == ']' || ch == '}') depth--
            if (depth !in 0..24) return null
        }
    }
    if (quoted || depth != 0) return null
    return try { Json.parseToJsonElement(raw) } catch (_: IllegalArgumentException) { null }
}
