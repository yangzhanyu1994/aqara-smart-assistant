package com.aqaraassistant.app.storage

import android.content.Context
import android.content.SharedPreferences
import com.aqaraassistant.app.custommcp.CustomMcpServerProfile
import com.aqaraassistant.app.model.TextModelProfile
import com.aqaraassistant.app.proactive.ProactiveIntelligencePrefs
import com.aqaraassistant.app.permissions.AppPermissionKind

data class VoiceSpeakerOption(val id: String, val label: String)

enum class VoiceSttProvider(val label: String) {
    DOUBAO("豆包实时语音识别"),
    MODELBEST("面壁 MiniCPM-o 语音转文字"),
    ON_DEVICE("手机系统语音识别（免 Key）"),
}

enum class VoiceTtsProvider(val label: String) {
    DOUBAO("豆包流式 TTS"),
    MODELBEST("面壁 ModelBest TTS（VoxCPM2）"),
}

enum class VoiceCallProvider(val label: String) {
    PIPELINE("标准对话管线（STT + 工作模型 + TTS，支持全量 MCP）"),
    MODELBEST_REALTIME_O5("面壁 MiniCPM-o 5 FC 双工实时通话（超低延迟 + 控家）"),
    MODELBEST_REALTIME_O45("面壁 MiniCPM-o 4.5 实时通话（端到端语音）"),
}

data class HiddenDeviceRecord(val stableId: String, val displayName: String)

enum class ThemePreference(val label: String) {
    System("跟随系统（自动切换日/夜磨砂）"),
    Day("日间磨砂玻璃"),
    Night("夜间磨砂玻璃"),
}

enum class AppLanguagePreference(val tag: String?) {
    System(null),
    Chinese("zh"),
    English("en"),
}

/** 工作模型运行模式：端侧纯本地 MiniCPM / 云端 API / 智能混合。 */
enum class ModelRunMode(val label: String, val shortTag: String) {
    ON_DEVICE("端侧模式（MiniCPM 本地推理）", "端侧 MiniCPM"),
    CLOUD("云端模式（API 模型）", "云端 API"),
    HYBRID("智能混合（优先端侧）", "智能混合"),
}

data class VoicePreferences(
    val speakerId: String = DefaultSpeakerId,
    val continuousCall: Boolean = true,
    val autoSpeak: Boolean = true,
    val allowInterrupt: Boolean = true,
    /** Auto hang up / close when no valid speech during listen (seconds). */
    val listenIdleTimeoutSeconds: Int = DEFAULT_LISTEN_IDLE_TIMEOUT_SECONDS,
    val themeMode: ThemePreference = ThemePreference.System,
    val sttProvider: VoiceSttProvider = VoiceSttProvider.DOUBAO,
    val ttsProvider: VoiceTtsProvider = VoiceTtsProvider.DOUBAO,
    val callProvider: VoiceCallProvider = VoiceCallProvider.PIPELINE,
    val modelBestTtsModel: String = DEFAULT_MODELBEST_TTS_MODEL,
    val modelBestTtsStyle: String = "",
    val modelBestRealtimeModel: String = DEFAULT_MODELBEST_O5_MODEL,
    val modelBestRealtimeO45Model: String = DEFAULT_MODELBEST_O45_MODEL,
) {
    companion object {
        const val DEFAULT_LISTEN_IDLE_TIMEOUT_SECONDS = 5
        const val DefaultSpeakerId = "zh_female_vv_uranus_bigtts"
        const val DEFAULT_MODELBEST_TTS_MODEL = "VoxCPM2"
        const val DEFAULT_MODELBEST_O5_MODEL = "minicpm-o5-realtime"
        const val DEFAULT_MODELBEST_O45_MODEL = "MiniCPM-o-4.5-Realtime"
        val Speakers = listOf(
            VoiceSpeakerOption("zh_female_vv_uranus_bigtts", "甜美女声（默认）"),
            VoiceSpeakerOption("zh_male_M392_conversation_wvae_bigtts", "自然男声"),
            VoiceSpeakerOption("zh_female_cancan_mars_bigtts", "温柔女声"),
        )
        val ModelBestTtsStyles = listOf(
            VoiceSpeakerOption("", "默认自然音色"),
            VoiceSpeakerOption("(温柔、语速平缓)", "温柔舒缓女声"),
            VoiceSpeakerOption("(清脆、自然热情)", "清脆活泼女声"),
            VoiceSpeakerOption("(沉稳、自然男声)", "沉稳自然男声"),
        )
    }
}

/**
 * Stores non-secret UI customization (custom device names, hidden devices, voice & theme preferences)
 * locally in SharedPreferences. Credentials never enter this store.
 */
class LocalPreferencesStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun customNames(): Map<String, String> =
        prefs.all.mapNotNull { (key, value) ->
            if (key.startsWith(PREFIX_RENAME) && value is String && value.isNotBlank()) {
                key.removePrefix(PREFIX_RENAME) to value
            } else null
        }.toMap()

    fun setCustomName(stableId: String, customName: String?) {
        val trimmed = customName?.trim().orEmpty()
        prefs.edit().apply {
            if (trimmed.isEmpty()) remove(PREFIX_RENAME + stableId)
            else putString(PREFIX_RENAME + stableId, trimmed.take(40))
        }.apply()
    }

    fun hiddenDevices(): List<HiddenDeviceRecord> =
        prefs.all.mapNotNull { (key, value) ->
            if (key.startsWith(PREFIX_HIDDEN) && value is String) {
                HiddenDeviceRecord(key.removePrefix(PREFIX_HIDDEN), value.ifBlank { "未命名设备" })
            } else null
        }.sortedBy { it.displayName }

    fun hiddenIds(): Set<String> =
        prefs.all.keys.filter { it.startsWith(PREFIX_HIDDEN) }.map { it.removePrefix(PREFIX_HIDDEN) }.toSet()

    fun setHidden(stableId: String, displayName: String, hidden: Boolean) {
        prefs.edit().apply {
            if (hidden) putString(PREFIX_HIDDEN + stableId, displayName.trim().ifBlank { "未命名设备" })
            else remove(PREFIX_HIDDEN + stableId)
        }.apply()
    }

    fun deviceOrder(): List<String> =
        prefs.getString(KEY_DEVICE_ORDER, null)
            ?.split('\n')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

    fun setDeviceOrder(orderedStableIds: List<String>) {
        prefs.edit().putString(KEY_DEVICE_ORDER, orderedStableIds.distinct().joinToString("\n")).apply()
    }

    fun voicePreferences(): VoicePreferences = VoicePreferences(
        speakerId = prefs.getString(KEY_SPEAKER, VoicePreferences.DefaultSpeakerId)
            ?.takeIf { it.isNotBlank() } ?: VoicePreferences.DefaultSpeakerId,
        continuousCall = prefs.getBoolean(KEY_CONTINUOUS_CALL, true),
        autoSpeak = prefs.getBoolean(KEY_AUTO_SPEAK, true),
        allowInterrupt = prefs.getBoolean(KEY_ALLOW_INTERRUPT, true),
        listenIdleTimeoutSeconds = prefs.getInt(
            KEY_LISTEN_IDLE_TIMEOUT_SEC,
            VoicePreferences.DEFAULT_LISTEN_IDLE_TIMEOUT_SECONDS,
        ).coerceIn(1, 120),
        themeMode = prefs.getString(KEY_THEME_MODE, ThemePreference.System.name)
            ?.let { saved -> ThemePreference.entries.firstOrNull { it.name == saved } }
            ?: ThemePreference.System,
        sttProvider = prefs.getString(KEY_VOICE_STT_PROVIDER, VoiceSttProvider.DOUBAO.name)
            ?.let { saved -> VoiceSttProvider.entries.firstOrNull { it.name == saved } }
            ?: VoiceSttProvider.DOUBAO,
        ttsProvider = prefs.getString(KEY_VOICE_TTS_PROVIDER, VoiceTtsProvider.DOUBAO.name)
            ?.let { saved -> VoiceTtsProvider.entries.firstOrNull { it.name == saved } }
            ?: VoiceTtsProvider.DOUBAO,
        callProvider = prefs.getString(KEY_VOICE_CALL_PROVIDER, VoiceCallProvider.PIPELINE.name)
            ?.let { saved -> VoiceCallProvider.entries.firstOrNull { it.name == saved } }
            ?: VoiceCallProvider.PIPELINE,
        modelBestTtsModel = prefs.getString(KEY_MODELBEST_TTS_MODEL, VoicePreferences.DEFAULT_MODELBEST_TTS_MODEL)
            ?.takeIf { it.isNotBlank() } ?: VoicePreferences.DEFAULT_MODELBEST_TTS_MODEL,
        modelBestTtsStyle = prefs.getString(KEY_MODELBEST_TTS_STYLE, "") ?: "",
        modelBestRealtimeModel = prefs.getString(KEY_MODELBEST_RT_O5_MODEL, VoicePreferences.DEFAULT_MODELBEST_O5_MODEL)
            ?.takeIf { it.isNotBlank() } ?: VoicePreferences.DEFAULT_MODELBEST_O5_MODEL,
        modelBestRealtimeO45Model = prefs.getString(KEY_MODELBEST_RT_O45_MODEL, VoicePreferences.DEFAULT_MODELBEST_O45_MODEL)
            ?.takeIf { it.isNotBlank() } ?: VoicePreferences.DEFAULT_MODELBEST_O45_MODEL,
    )

    fun proactiveIntelligencePrefs(): ProactiveIntelligencePrefs = ProactiveIntelligencePrefs(
        enabled = prefs.getBoolean(KEY_PROACTIVE_ENABLED, true),
        dailyPushLimit = prefs.getInt(KEY_PROACTIVE_DAILY_LIMIT, ProactiveIntelligencePrefs.DEFAULT_DAILY_PUSH_LIMIT)
            .coerceIn(1, 20),
        dndStartHour = prefs.getInt(KEY_PROACTIVE_DND_START, 22).coerceIn(0, 23),
        dndEndHour = prefs.getInt(KEY_PROACTIVE_DND_END, 8).coerceIn(0, 23),
        minPatternCount = prefs.getInt(KEY_PROACTIVE_MIN_COUNT, ProactiveIntelligencePrefs.DEFAULT_MIN_PATTERN_COUNT)
            .coerceIn(2, 12),
        minConfidence = prefs.getFloat(KEY_PROACTIVE_MIN_CONF, ProactiveIntelligencePrefs.DEFAULT_MIN_CONFIDENCE)
            .coerceIn(0.2f, 1f),
    )

    fun updateProactiveIntelligencePrefs(
        transform: (ProactiveIntelligencePrefs) -> ProactiveIntelligencePrefs,
    ): ProactiveIntelligencePrefs {
        val updated = transform(proactiveIntelligencePrefs())
        prefs.edit()
            .putBoolean(KEY_PROACTIVE_ENABLED, updated.enabled)
            .putInt(KEY_PROACTIVE_DAILY_LIMIT, updated.dailyPushLimit)
            .putInt(KEY_PROACTIVE_DND_START, updated.dndStartHour)
            .putInt(KEY_PROACTIVE_DND_END, updated.dndEndHour)
            .putInt(KEY_PROACTIVE_MIN_COUNT, updated.minPatternCount)
            .putFloat(KEY_PROACTIVE_MIN_CONF, updated.minConfidence)
            .apply()
        return updated
    }

    fun updateVoicePreferences(transform: (VoicePreferences) -> VoicePreferences): VoicePreferences {
        val updated = transform(voicePreferences())
        prefs.edit()
            .putString(KEY_SPEAKER, updated.speakerId)
            .putBoolean(KEY_CONTINUOUS_CALL, updated.continuousCall)
            .putBoolean(KEY_AUTO_SPEAK, updated.autoSpeak)
            .putBoolean(KEY_ALLOW_INTERRUPT, updated.allowInterrupt)
            .putInt(KEY_LISTEN_IDLE_TIMEOUT_SEC, updated.listenIdleTimeoutSeconds.coerceIn(1, 120))
            .putString(KEY_THEME_MODE, updated.themeMode.name)
            .putString(KEY_VOICE_STT_PROVIDER, updated.sttProvider.name)
            .putString(KEY_VOICE_TTS_PROVIDER, updated.ttsProvider.name)
            .putString(KEY_VOICE_CALL_PROVIDER, updated.callProvider.name)
            .putString(KEY_MODELBEST_TTS_MODEL, updated.modelBestTtsModel)
            .putString(KEY_MODELBEST_TTS_STYLE, updated.modelBestTtsStyle)
            .putString(KEY_MODELBEST_RT_O5_MODEL, updated.modelBestRealtimeModel)
            .putString(KEY_MODELBEST_RT_O45_MODEL, updated.modelBestRealtimeO45Model)
            .apply()
        return updated
    }

    fun loadTextModelProfiles(): List<TextModelProfile> =
        TextModelProfile.decodeProfilesJson(prefs.getString(KEY_TEXT_MODEL_PROFILES, null))

    fun saveTextModelProfiles(profiles: List<TextModelProfile>) {
        prefs.edit()
            .putString(KEY_TEXT_MODEL_PROFILES, TextModelProfile.encodeProfilesJson(profiles))
            .apply()
    }

    fun activeTextModelId(): String? = prefs.getString(KEY_ACTIVE_TEXT_MODEL, null)?.takeIf { it.isNotBlank() }

    fun setActiveTextModelId(id: String?) {
        prefs.edit().apply {
            if (id.isNullOrBlank()) remove(KEY_ACTIVE_TEXT_MODEL) else putString(KEY_ACTIVE_TEXT_MODEL, id)
        }.apply()
    }

    fun modelRunMode(): ModelRunMode =
        prefs.getString(KEY_MODEL_RUN_MODE, ModelRunMode.CLOUD.name)
            ?.let { saved -> ModelRunMode.entries.firstOrNull { it.name == saved } }
            ?: ModelRunMode.CLOUD

    fun setModelRunMode(mode: ModelRunMode) {
        prefs.edit().putString(KEY_MODEL_RUN_MODE, mode.name).apply()
    }

    fun activeLocalModelId(): String? =
        prefs.getString(KEY_ACTIVE_LOCAL_MODEL, null)?.takeIf { it.isNotBlank() }

    fun setActiveLocalModelId(id: String?) {
        prefs.edit().apply {
            if (id.isNullOrBlank()) remove(KEY_ACTIVE_LOCAL_MODEL) else putString(KEY_ACTIVE_LOCAL_MODEL, id)
        }.apply()
    }

    fun hybridAllowCloudFallback(): Boolean = prefs.getBoolean(KEY_HYBRID_ALLOW_CLOUD, false)

    fun setHybridAllowCloudFallback(allowed: Boolean) {
        prefs.edit().putBoolean(KEY_HYBRID_ALLOW_CLOUD, allowed).apply()
    }

    fun localModelUseMirror(): Boolean = prefs.getBoolean(KEY_LOCAL_MODEL_MIRROR, true)

    fun setLocalModelUseMirror(useMirror: Boolean) {
        prefs.edit().putBoolean(KEY_LOCAL_MODEL_MIRROR, useMirror).apply()
    }

    fun localPartialGpu() = prefs.getBoolean("local_partial_gpu", false)

    fun setLocalPartialGpu(enabled: Boolean) {
        prefs.edit().putBoolean("local_partial_gpu", enabled).apply()
    }

    fun localModelUseGpu(): Boolean = prefs.getBoolean(KEY_LOCAL_MODEL_USE_GPU, false)

    fun setLocalModelUseGpu(useGpu: Boolean) {
        prefs.edit().putBoolean(KEY_LOCAL_MODEL_USE_GPU, useGpu).apply()
    }

    fun pendingLocalModelLoad(): String? =
        prefs.getString(KEY_LOCAL_MODEL_LOAD_PENDING, null)?.takeIf { it.isNotBlank() }

    /** 同步落盘（commit），确保原生层加载期间若触发 Native Crash，冷启动可立即感知并熔断。 */
    fun markLocalModelLoadPending(modelId: String, useGpu: Boolean) {
        prefs.edit()
            .putString(KEY_LOCAL_MODEL_LOAD_PENDING, "$modelId|${if (useGpu) "gpu" else "cpu"}")
            .commit()
    }

    fun clearLocalModelLoadPending() {
        prefs.edit().remove(KEY_LOCAL_MODEL_LOAD_PENDING).commit()
    }

    fun loadCustomMcpServers(): List<CustomMcpServerProfile> {
        val raw = CustomMcpServerProfile.decodeProfilesJson(prefs.getString(KEY_CUSTOM_MCP_PROFILES, null))
        val deduped = CustomMcpServerProfile.dedupeLoaded(raw)
        if (deduped.size != raw.size) {
            saveCustomMcpServers(deduped)
        }
        return deduped
    }

    fun saveCustomMcpServers(profiles: List<CustomMcpServerProfile>) {
        prefs.edit()
            .putString(KEY_CUSTOM_MCP_PROFILES, CustomMcpServerProfile.encodeProfilesJson(profiles))
            .apply()
    }

    fun appLanguage(): AppLanguagePreference =
        prefs.getString(KEY_APP_LANGUAGE, AppLanguagePreference.System.name)
            ?.let { saved -> AppLanguagePreference.entries.firstOrNull { it.name == saved } }
            ?: AppLanguagePreference.System

    fun setAppLanguage(preference: AppLanguagePreference) {
        prefs.edit().putString(KEY_APP_LANGUAGE, preference.name).apply()
    }

    fun autoUpdateEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_UPDATE, true)

    fun setAutoUpdateEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_UPDATE, enabled).apply()
    }

    fun updateManifestUrl(): String =
        prefs.getString(KEY_UPDATE_MANIFEST_URL, null)?.takeIf { it.startsWith("https://") }
            ?: com.aqaraassistant.app.update.AppUpdateManifest.DEFAULT_MANIFEST_URL

    fun setUpdateManifestUrl(url: String) {
        val trimmed = url.trim()
        prefs.edit().apply {
            if (trimmed.startsWith("https://")) putString(KEY_UPDATE_MANIFEST_URL, trimmed.take(512))
            else remove(KEY_UPDATE_MANIFEST_URL)
        }.apply()
    }

    fun lastUpdateCheckAtMs(): Long = prefs.getLong(KEY_LAST_UPDATE_CHECK_AT, 0L)

    fun setLastUpdateCheckAtMs(atMs: Long) {
        prefs.edit().putLong(KEY_LAST_UPDATE_CHECK_AT, atMs.coerceAtLeast(0L)).apply()
    }

    fun cachedHomeLocation(): String? =
        prefs.getString(KEY_HOME_LOC_LABEL, null)?.takeIf { it.isNotBlank() }

    fun cachedHomeCoordinates(): Pair<Double, Double>? {
        if (!prefs.contains(KEY_HOME_LOC_LAT) || !prefs.contains(KEY_HOME_LOC_LON)) return null
        return prefs.getFloat(KEY_HOME_LOC_LAT, 0f).toDouble() to prefs.getFloat(KEY_HOME_LOC_LON, 0f).toDouble()
    }

    fun saveHomeLocationCache(label: String, lat: Double, lon: Double) {
        prefs.edit()
            .putString(KEY_HOME_LOC_LABEL, label.take(64))
            .putLong(KEY_HOME_LOC_AT, System.currentTimeMillis())
            .putFloat(KEY_HOME_LOC_LAT, lat.toFloat())
            .putFloat(KEY_HOME_LOC_LON, lon.toFloat())
            .apply()
    }

    fun isHomeLocationCacheStale(ttlMs: Long = HOME_LOC_CACHE_TTL_MS): Boolean {
        val at = prefs.getLong(KEY_HOME_LOC_AT, 0L)
        return at == 0L || System.currentTimeMillis() - at > ttlMs
    }

    fun wasPermissionAsked(kind: AppPermissionKind): Boolean =
        prefs.getBoolean("$KEY_PERM_ASKED${kind.name}", false)

    fun markPermissionAsked(kind: AppPermissionKind) {
        prefs.edit().putBoolean("$KEY_PERM_ASKED${kind.name}", true).apply()
    }

    private companion object {
        const val HOME_LOC_CACHE_TTL_MS = 30L * 60L * 1000L
        const val PREFS_NAME = "aqara_v3_local_prefs"
        const val PREFIX_RENAME = "rename::"
        const val PREFIX_HIDDEN = "hidden::"
        const val KEY_SPEAKER = "voice_speaker_id"
        const val KEY_CONTINUOUS_CALL = "voice_continuous_call"
        const val KEY_AUTO_SPEAK = "voice_auto_speak"
        const val KEY_ALLOW_INTERRUPT = "voice_allow_interrupt"
        const val KEY_LISTEN_IDLE_TIMEOUT_SEC = "voice_listen_idle_timeout_sec"
        const val KEY_PROACTIVE_ENABLED = "proactive_enabled"
        const val KEY_PROACTIVE_DAILY_LIMIT = "proactive_daily_limit"
        const val KEY_PROACTIVE_DND_START = "proactive_dnd_start"
        const val KEY_PROACTIVE_DND_END = "proactive_dnd_end"
        const val KEY_PROACTIVE_MIN_COUNT = "proactive_min_pattern_count"
        const val KEY_PROACTIVE_MIN_CONF = "proactive_min_confidence"
        const val KEY_THEME_MODE = "ui_theme_mode"
        const val KEY_DEVICE_ORDER = "home_device_order"
        const val KEY_TEXT_MODEL_PROFILES = "text_model_profiles_json"
        const val KEY_CUSTOM_MCP_PROFILES = "custom_mcp_profiles_json"
        const val KEY_ACTIVE_TEXT_MODEL = "active_text_model_id"
        const val KEY_APP_LANGUAGE = "app_language"
        const val KEY_AUTO_UPDATE = "auto_update_enabled"
        const val KEY_UPDATE_MANIFEST_URL = "update_manifest_url"
        const val KEY_LAST_UPDATE_CHECK_AT = "update_last_check_at_ms"
        const val KEY_HOME_LOC_LABEL = "home_loc_label"
        const val KEY_HOME_LOC_AT = "home_loc_at_ms"
        const val KEY_HOME_LOC_LAT = "home_loc_lat"
        const val KEY_HOME_LOC_LON = "home_loc_lon"
        const val KEY_PERM_ASKED = "perm_asked_"
        const val KEY_MODEL_RUN_MODE = "model_run_mode_v1"
        const val KEY_ACTIVE_LOCAL_MODEL = "active_local_model_id_v1"
        const val KEY_HYBRID_ALLOW_CLOUD = "hybrid_allow_cloud_fallback_v1"
        const val KEY_LOCAL_MODEL_MIRROR = "local_model_use_mirror_v1"
        const val KEY_LOCAL_MODEL_USE_GPU = "local_model_use_gpu_v2"
        const val KEY_LOCAL_MODEL_LOAD_PENDING = "local_model_load_pending_v1"
        const val KEY_VOICE_STT_PROVIDER = "voice_stt_provider_v1"
        const val KEY_VOICE_TTS_PROVIDER = "voice_tts_provider_v1"
        const val KEY_VOICE_CALL_PROVIDER = "voice_call_provider_v1"
        const val KEY_MODELBEST_TTS_MODEL = "voice_modelbest_tts_model_v1"
        const val KEY_MODELBEST_TTS_STYLE = "voice_modelbest_tts_style_v1"
        const val KEY_MODELBEST_RT_O5_MODEL = "voice_modelbest_rt_o5_model_v1"
        const val KEY_MODELBEST_RT_O45_MODEL = "voice_modelbest_rt_o45_model_v1"
    }
}
