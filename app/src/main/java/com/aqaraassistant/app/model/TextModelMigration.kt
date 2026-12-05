package com.aqaraassistant.app.model

import com.aqaraassistant.app.security.GeminiTextCredential
import com.aqaraassistant.app.security.ProviderSecretStore
import com.aqaraassistant.app.storage.LocalPreferencesStore

suspend fun migrateLegacyCredentials(
    secrets: ProviderSecretStore,
    store: LocalPreferencesStore,
): List<TextModelProfile> {
    val existing = store.loadTextModelProfiles()
    if (existing.isNotEmpty()) return existing

    val profiles = mutableListOf<TextModelProfile>()
    when (val deepSeek = secrets.load("deepseek")) {
        is ProviderSecretStore.ReadResult.Available -> {
            val profile = TextModelProfile.create(
                id = "deepseek",
                name = "DeepSeek",
                protocol = TextModelProtocol.OPENAI_COMPATIBLE,
                model = "deepseek-chat",
                endpoint = TextModelProfile.normalizeCompletionsUrl("https://api.deepseek.com/chat/completions"),
            ) ?: return emptyList()
            if (secrets.save(profile.secretStorageKey(), deepSeek.value) == ProviderSecretStore.WriteResult.Saved) {
                profiles += profile
            }
        }
        else -> Unit
    }
    when (val gemini = secrets.load("gemini")) {
        is ProviderSecretStore.ReadResult.Available -> {
            val credential = GeminiTextCredential.decode(gemini.value) ?: return profiles
            val profile = TextModelProfile.create(
                id = "gemini",
                name = "Gemini",
                protocol = TextModelProtocol.GEMINI_NATIVE,
                model = credential.model,
            ) ?: return profiles
            if (secrets.save(profile.secretStorageKey(), credential.key) == ProviderSecretStore.WriteResult.Saved) {
                profiles += profile
            }
        }
        else -> Unit
    }
    if (profiles.isEmpty()) return emptyList()
    store.saveTextModelProfiles(profiles)
    val active = profiles.firstOrNull { it.id == "deepseek" }?.id ?: profiles.first().id
    store.setActiveTextModelId(active)
    return profiles
}