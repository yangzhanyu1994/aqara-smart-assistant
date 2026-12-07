package com.aqaraassistant.app.aqaramcp

import com.aqaraassistant.app.model.TextModelProtocol
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import mcp.McpArgumentValidator

object LlmToolSchemaSanitizer {
    private val allowedKeys = setOf(
        "type", "properties", "required", "description", "items", "enum",
        "minimum", "maximum", "minItems", "maxItems", "default",
    )

    private val injectionTagsRegex = Regex(
        """(?i)(<\|im_start\|>|<\|im_end\|>|</?tools>|</?function>|</?tool_response>|ignore\s+previous\s+instructions)""",
    )

    /** 清洗远端工具描述，移除控制字符及提示注入边界标签。 */
    fun sanitizeToolDescription(raw: String, maxChars: Int = 360): String {
        val cleaned = raw
            .replace(Regex("[\\u0000-\\u001F\\u007F]"), " ")
            .let { injectionTagsRegex.replace(it, " ") }
            .replace(Regex("\\s+"), " ")
            .trim()
        return cleaned.take(maxChars)
    }

    /** 根据已发现的工具 Schema 校验模型生成的调用参数。 */
    fun validateArgumentsAgainstSchema(arguments: JsonObject, schema: JsonObject): String? {
        if (schema.isEmpty()) return null
        return McpArgumentValidator.validate(arguments, Json.encodeToString(JsonObject.serializer(), schema))
    }

    fun sanitize(protocol: TextModelProtocol, schema: JsonObject): JsonObject {
        val trimmed = trimSchema(schema, depth = 0)
        return when (protocol) {
            TextModelProtocol.GEMINI_NATIVE -> geminiCompatible(trimmed)
            TextModelProtocol.ANTHROPIC -> trimmed
            TextModelProtocol.OPENAI_COMPATIBLE -> trimmed
        }
    }

    private fun geminiCompatible(schema: JsonObject): JsonObject {
        val type = schema["type"]?.primitiveString() ?: "object"
        val properties = schema["properties"]?.jsonObject()?.entries?.associate { (key, value) ->
            key to sanitizeProperty(value)
        }.orEmpty()
        return buildJsonObject {
            put("type", JsonPrimitive(type))
            if (properties.isNotEmpty()) {
                put("properties", buildJsonObject { properties.forEach { (k, v) -> put(k, v) } })
            }
            schema["required"]?.let { put("required", it) }
            put("description", JsonPrimitive(schema["description"]?.primitiveString().orEmpty().take(512)))
        }
    }

    private fun sanitizeProperty(element: JsonElement): JsonElement {
        val obj = element.jsonObject() ?: return element
        val type = obj["type"]?.primitiveString() ?: "string"
        return buildJsonObject {
            put("type", JsonPrimitive(type))
            obj["description"]?.let { put("description", JsonPrimitive(it.primitiveString().take(240))) }
            obj["enum"]?.let { put("enum", it) }
            obj["items"]?.jsonObject()?.let { nested ->
                put("items", sanitizeProperty(nested))
            }
        }
    }

    private fun trimSchema(schema: JsonObject, depth: Int): JsonObject {
        if (depth > 6) {
            return buildJsonObject {
                put("type", JsonPrimitive("object"))
                put("properties", buildJsonObject {})
            }
        }
        return buildJsonObject {
            for ((key, value) in schema) {
                if (key !in allowedKeys) continue
                when (key) {
                    "properties" -> {
                        val props = value.jsonObject() ?: continue
                        if (props.size > 48) {
                            put(key, buildJsonObject {
                                props.entries.take(48).forEach { (pk, pv) ->
                                    put(pk, when (pv) {
                                        is JsonObject -> trimSchema(pv, depth + 1)
                                        else -> pv
                                    })
                                }
                            })
                        } else {
                            put(key, buildJsonObject {
                                props.forEach { (pk, pv) ->
                                    put(pk, when (pv) {
                                        is JsonObject -> trimSchema(pv, depth + 1)
                                        else -> pv
                                    })
                                }
                            })
                        }
                    }
                    "required" -> {
                        val required = value as? JsonArray ?: continue
                        put("required", buildJsonArray {
                            required.take(32).forEach { add(it) }
                        })
                    }
                    "description" -> put(key, JsonPrimitive(value.primitiveString().take(600)))
                    else -> put(key, value)
                }
            }
            if (schema["type"] == null) put("type", JsonPrimitive("object"))
        }
    }

    private fun JsonElement.primitiveString(): String =
        (this as? JsonPrimitive)?.content.orEmpty()

    private fun JsonElement.jsonObject(): JsonObject? = this as? JsonObject
}