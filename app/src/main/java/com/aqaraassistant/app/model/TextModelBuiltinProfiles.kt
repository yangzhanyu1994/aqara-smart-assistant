package com.aqaraassistant.app.model

import com.aqaraassistant.app.security.ProviderSecretStore
import com.aqaraassistant.app.storage.LocalPreferencesStore

/** Built-in text model profiles shipped with the app (not user-deletable). */
object TextModelBuiltinProfiles {
    const val DEEPSEEK_ID: String = "deepseek"

    fun isBuiltinProfileId(id: String): Boolean = id == DEEPSEEK_ID

    fun deepSeekProfile(): TextModelProfile? = TextModelProfile.create(
        id = DEEPSEEK_ID,
        name = "DeepSeek",
        protocol = TextModelProtocol.OPENAI_COMPATIBLE,
        model = "deepseek-chat",
        endpoint = TextModelProfile.normalizeCompletionsUrl("https://api.deepseek.com/chat/completions"),
    )

    /** Ensures built-in profiles exist without altering user profiles, keys, or order of existing entries. */
    fun ensureBuiltinProfiles(profiles: List<TextModelProfile>): List<TextModelProfile> {
        if (profiles.any { it.id == DEEPSEEK_ID }) return profiles
        val builtin = deepSeekProfile() ?: return profiles
        return listOf(builtin) + profiles
    }

    fun resolveActiveTextModelId(
        profiles: List<TextModelProfile>,
        storedActiveId: String?,
    ): String? {
        if (storedActiveId != null && profiles.any { it.id == storedActiveId }) return storedActiveId
        return profiles.firstOrNull { it.id == DEEPSEEK_ID }?.id ?: profiles.firstOrNull()?.id
    }
}

/**
 * Legacy credential migration, built-in seeding, and default active model selection.
 * Safe to call on every cold start.
 */
suspend fun hydrateTextModelProfiles(
    secrets: ProviderSecretStore,
    store: LocalPreferencesStore,
): List<TextModelProfile> {
    var profiles = store.loadTextModelProfiles()
    if (profiles.isEmpty()) {
        profiles = migrateLegacyCredentials(secrets, store)
    }
    val withBuiltins = TextModelBuiltinProfiles.ensureBuiltinProfiles(profiles)
    if (withBuiltins != profiles) {
        store.saveTextModelProfiles(withBuiltins)
        profiles = withBuiltins
    }
    val resolvedActive = TextModelBuiltinProfiles.resolveActiveTextModelId(profiles, store.activeTextModelId())
    if (resolvedActive != store.activeTextModelId()) {
        store.setActiveTextModelId(resolvedActive)
    }
    return profiles
}