package com.aqaraassistant.app.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

enum class TextModelProtocol {
    OPENAI_COMPATIBLE,
    ANTHROPIC,
    GEMINI_NATIVE,
}

data class TextModelProfile(
    val id: String,
    val name: String,
    val protocol: TextModelProtocol,
    val model: String,
    val endpoint: String,
) {
    fun secretStorageKey(): String = secretStorageKey(id)

    fun encodeLines(): String = listOf(id, name, protocol.name, model, endpoint).joinToString("\n")

    companion object {
        private val safeId = Regex("[a-z][a-z0-9_-]{0,48}")
        private val safeName = Regex("[\\u0001-\\uffff]{1,64}")
        private val safeModel = Regex("[A-Za-z0-9._:-]{1,128}")
        private val safeEndpoint = Regex("https://[A-Za-z0-9._~:/?#\\[\\]@!$&'()*+,;=%-]{0,512}")

        fun secretStorageKey(id: String): String = "text-model-$id"

        fun normalizeCompletionsUrl(raw: String): String {
            var url = raw.trim().trimEnd('/')
            if (url.contains("/chat/completions", ignoreCase = true)) {
                val marker = "/chat/completions"
                val index = url.indexOf(marker, ignoreCase = true)
                return url.substring(0, index + marker.length)
            }
            return when {
                url.endsWith("/v1", ignoreCase = true) -> "$url/chat/completions"
                else -> "$url/v1/chat/completions"
            }
        }

        fun normalizeAnthropicBase(raw: String): String {
            var base = raw.trim().trimEnd('/')
            if (base.endsWith("/v1/messages", ignoreCase = true)) {
                base = base.removeSuffix("/v1/messages").trimEnd('/')
            } else if (base.endsWith("/v1", ignoreCase = true)) {
                base = base.removeSuffix("/v1").trimEnd('/')
            }
            return base
        }

        fun decodeLines(record: String): TextModelProfile? {
            if (record.length > 1024 || record.count { it == '\n' } != 4) return null
            val lines = record.lines()
            if (lines.size != 5) return null
            val protocol = runCatching { TextModelProtocol.valueOf(lines[2]) }.getOrNull() ?: return null
            return create(lines[0], lines[1], protocol, lines[3], lines[4])
        }

        fun create(
            id: String,
            name: String,
            protocol: TextModelProtocol,
            model: String,
            endpoint: String = "",
        ): TextModelProfile? {
            val normalizedEndpoint = when (protocol) {
                TextModelProtocol.OPENAI_COMPATIBLE -> normalizeCompletionsUrl(endpoint)
                TextModelProtocol.ANTHROPIC -> normalizeAnthropicBase(endpoint)
                TextModelProtocol.GEMINI_NATIVE -> ""
            }
            if (!safeId.matches(id) || !safeName.matches(name) || !safeModel.matches(model)) return null
            if (protocol != TextModelProtocol.GEMINI_NATIVE) {
                if (normalizedEndpoint.isBlank() || !safeEndpoint.matches(normalizedEndpoint)) return null
            } else if (endpoint.isNotBlank()) return null
            return TextModelProfile(id, name, protocol, model, normalizedEndpoint)
        }

        fun encodeProfilesJson(profiles: List<TextModelProfile>): String {
            val array = buildJsonArray {
                profiles.forEach { profile ->
                    add(
                        buildJsonObject {
                            put("id", profile.id)
                            put("name", profile.name)
                            put("protocol", profile.protocol.name)
                            put("model", profile.model)
                            put("endpoint", profile.endpoint)
                        },
                    )
                }
            }
            return array.toString()
        }

        fun decodeProfilesJson(raw: String?): List<TextModelProfile> {
            if (raw.isNullOrBlank()) return emptyList()
            return try {
                val elements = Json.parseToJsonElement(raw).jsonArray
                elements.mapNotNull { element ->
                    val obj = element.jsonObject
                    val protocol = runCatching {
                        TextModelProtocol.valueOf(obj.getValue("protocol").jsonPrimitive.content)
                    }.getOrNull() ?: return@mapNotNull null
                    create(
                        id = obj.getValue("id").jsonPrimitive.content,
                        name = obj.getValue("name").jsonPrimitive.content,
                        protocol = protocol,
                        model = obj.getValue("model").jsonPrimitive.content,
                        endpoint = obj.getValue("endpoint")?.jsonPrimitive?.content.orEmpty(),
                    )
                }
            } catch (_: IllegalArgumentException) {
                emptyList()
            }
        }
    }
}