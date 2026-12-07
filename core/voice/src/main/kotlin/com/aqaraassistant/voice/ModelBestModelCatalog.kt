package com.aqaraassistant.voice

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 通过 `/v1/models` 发现的面壁可用模型分类。
 */
data class ModelBestDiscoveredModels(
    val allIds: List<String>,
    val realtimeIds: List<String>,
    val preferredO5Id: String?,
    val preferredO45Id: String?,
    val preferredTtsId: String?,
)

/**
 * 查询面壁平台 `/v1/models`，自动识别账号当前已开通的实时与语音合成模型 ID，避免手写名称导致的 HTTP 404。
 */
class ModelBestModelCatalog internal constructor(
    private val httpClient: OkHttpClient,
) {
    constructor() : this(DoubaoVoiceHttpClient.instance)

    suspend fun fetchAvailableModels(
        apiKey: String,
        baseUrl: String = DEFAULT_BASE_URL,
    ): Result<ModelBestDiscoveredModels> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty() || cleanKey.any { it !in '!'..'~' }) {
            return@withContext Result.failure(IllegalArgumentException("面壁 API Key 格式无效"))
        }
        val cleanBase = baseUrl.trim().trimEnd('/')
        val request = Request.Builder()
            .url("$cleanBase/v1/models")
            .get()
            .header("Authorization", "Bearer $cleanKey")
            .build()
        runCatching {
            httpClient.newCall(request).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty().trim()
                if (!resp.isSuccessful) {
                    val serverMsg = extractServerErrorMessage(rawBody)
                    val prefix = when (resp.code) {
                        401, 403 -> "面壁 API Key 鉴权失败（HTTP ${resp.code}）"
                        429 -> "请求频繁或额度受限（HTTP 429）"
                        else -> "获取模型列表失败（HTTP ${resp.code}）"
                    }
                    throw IllegalStateException(
                        if (serverMsg != null) "$prefix：$serverMsg" else prefix,
                    )
                }
                val root = Json.parseToJsonElement(rawBody) as? JsonObject
                    ?: throw IllegalStateException("模型列表响应格式异常")
                val data = root["data"] as? JsonArray
                    ?: throw IllegalStateException("模型列表缺少 data 字段")
                val ids = data.mapNotNull { el ->
                    (el as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                }
                classify(ids)
            }
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.modelbest.cn"

        fun isO5ModelId(modelId: String): Boolean {
            val lower = modelId.lowercase()
            return lower.contains("o5") || lower.contains("o-5")
        }

        fun classify(ids: List<String>): ModelBestDiscoveredModels {
            val unique = ids.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            val realtime = unique.filter { id ->
                val lower = id.lowercase()
                lower.contains("realtime") || lower.contains("minicpm-o")
            }
            val preferredO5 = realtime.firstOrNull { isO5ModelId(it) }
            val preferredO45 = realtime.firstOrNull { it.lowercase().contains("4.5") }
                ?: realtime.firstOrNull { !isO5ModelId(it) }
                ?: realtime.firstOrNull()
            val preferredTts = unique.firstOrNull { id ->
                val lower = id.lowercase()
                lower.contains("voxcpm") || lower.contains("tts") || lower.contains("speech")
            }
            return ModelBestDiscoveredModels(
                allIds = unique,
                realtimeIds = realtime,
                preferredO5Id = preferredO5,
                preferredO45Id = preferredO45,
                preferredTtsId = preferredTts,
            )
        }

        internal fun extractServerErrorMessage(rawBody: String?): String? {
            if (rawBody.isNullOrBlank()) return null
            val json = runCatching { Json.parseToJsonElement(rawBody) as? JsonObject }.getOrNull()
            val fromJson = (json?.get("error") as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
                ?: json?.get("message")?.jsonPrimitive?.contentOrNull
                ?: (json?.get("error") as? JsonObject)?.get("code")?.jsonPrimitive?.contentOrNull
            val chosen = fromJson?.trim()?.takeIf { it.isNotEmpty() }
                ?: rawBody.trim().takeIf { !it.startsWith("<") }
            return chosen?.replace(Regex("\\s+"), " ")?.take(140)
        }
    }
}
