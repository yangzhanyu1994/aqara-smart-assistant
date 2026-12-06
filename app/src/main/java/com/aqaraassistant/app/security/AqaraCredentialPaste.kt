package com.aqaraassistant.app.security

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import mcp.AqaraMcp
import java.net.URI

internal class AqaraCredentialPaste private constructor(val token: String) {
    companion object {
        private val urlPattern = Regex("""https://[^\s"'<>，。]+""", RegexOption.IGNORE_CASE)
        private val bearer = Regex("""^Bearer\s+""", RegexOption.IGNORE_CASE)
        private val keyLine = Regex(
            """(?im)^[ \t]*(?:aqara_api_key|api[ _-]?key|authorization|bearer token|token|密钥)[ \t]*[:=：][ \t]*(.+?)[ \t]*$""",
        )

        fun parse(input: String): AqaraCredentialPaste? {
            if (input.length > 32768) return null
            val raw = input.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val pairs = if (raw.startsWith("{")) {
                val root = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
                val servers = root["mcpServers"] as? JsonObject
                (servers?.values ?: listOf(root)).mapNotNull { entry ->
                    val settings = entry as? JsonObject ?: return@mapNotNull null
                    val url = settings.string("url") ?: settings.string("aqara_mcp_url") ?: return@mapNotNull null
                    if (!isOfficial(url)) return@mapNotNull null
                    val headers = settings["headers"] as? JsonObject
                    val token = headers?.string("Authorization") ?: settings.string("aqara_api_key")
                        ?: settings.string("token") ?: return@mapNotNull null
                    token
                }
            } else {
                val urls = urlPattern.findAll(raw).toList()
                val url = urls.singleOrNull() ?: return null
                if (!isOfficial(url.value)) return null
                val labeledKey = keyLine.findAll(raw).toList()
                if (labeledKey.isEmpty()) {
                    val text = raw.removeRange(url.range).trim()
                    listOf(text)
                } else labeledKey.map { it.groupValues[1] }
            }
            val token = pairs.singleOrNull()?.trim()?.trim('"', '\'')?.replace(bearer, "") ?: return null
            return if (token.length in 1..8192 && token.all { it in '!'..'~' }) AqaraCredentialPaste(token) else null
        }

        private fun JsonObject.string(key: String): String? =
            (entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value as? JsonPrimitive)
                ?.takeIf { it.isString }?.content

        fun officialUrlInDraft(input: String): String? =
            urlPattern.findAll(input.take(32768)).map { it.value }.firstOrNull(::isOfficial)

        private fun isOfficial(url: String): Boolean {
            val parsed = runCatching { URI(url) }.getOrNull() ?: return false
            val official = AqaraMcp.config().endpoint
            return parsed.scheme.equals(official.scheme, ignoreCase = true) &&
                parsed.host.equals(official.host, ignoreCase = true) &&
                parsed.rawPath?.removeSuffix("/") == official.rawPath &&
                parsed.port in listOf(-1, 443) && parsed.rawUserInfo == null &&
                parsed.rawQuery == null && parsed.rawFragment == null
        }
    }
}
