package com.aqaraassistant.app.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Public update manifest (host on any HTTPS URL reachable without GitHub auth).
 *
 * Example:
 * ```json
 * {
 *   "version": "1.0.2",
 *   "versionCode": 4,
 *   "apkUrl": "https://cdn.example.com/aqara-smart-assistant-1.0.2.apk",
 *   "sha256": "abcdef…",
 *   "notes": "Bug fixes"
 * }
 * ```
 */
data class AppUpdateManifest(
    val version: String,
    val versionCode: Int,
    val apkUrl: String,
    val sha256: String,
    val notes: String = "",
) {
    companion object {
        /**
         * Placeholder default — replace with your public JSON URL (object storage, Pages, Gist raw, etc.).
         * Private GitHub Releases cannot be read without a token.
         */
        const val DEFAULT_MANIFEST_URL =
            "https://raw.githubusercontent.com/yangzhanyu1994/aqara-smart-assistant/main/docs/update-manifest.example.json"

        fun parse(raw: String): AppUpdateManifest? {
            if (raw.length > 32_768) return null
            val root = try {
                Json.parseToJsonElement(raw) as? JsonObject
            } catch (_: Exception) {
                null
            } ?: return null
            fun field(key: String): String? = root[key]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            val version = field("version") ?: return null
            val versionCode = root["versionCode"]?.jsonPrimitive?.intOrNull ?: return null
            if (versionCode !in 1..999_999) return null
            val apkUrl = field("apkUrl") ?: return null
            if (!apkUrl.startsWith("https://")) return null
            val sha = field("sha256") ?: return null
            if (!sha.matches(Regex("[0-9a-fA-F]{64}"))) return null
            return AppUpdateManifest(version, versionCode, apkUrl, sha.lowercase(), field("notes").orEmpty().take(4000))
        }
    }
}