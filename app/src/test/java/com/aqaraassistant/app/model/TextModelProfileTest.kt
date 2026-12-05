package com.aqaraassistant.app.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TextModelProfileTest {
    @Test
    fun normalizesOpenAiCompletionsUrl() {
        assertEquals(
            "https://api.example.com/v1/chat/completions",
            TextModelProfile.normalizeCompletionsUrl("https://api.example.com"),
        )
        assertEquals(
            "https://api.example.com/v1/chat/completions",
            TextModelProfile.normalizeCompletionsUrl("https://api.example.com/"),
        )
        assertEquals(
            "https://api.deepseek.com/chat/completions",
            TextModelProfile.normalizeCompletionsUrl("https://api.deepseek.com/chat/completions/"),
        )
    }

    @Test
    fun normalizesAnthropicBaseUrl() {
        assertEquals(
            "https://api.anthropic.com",
            TextModelProfile.normalizeAnthropicBase("https://api.anthropic.com/v1/messages"),
        )
        assertEquals(
            "https://proxy.example",
            TextModelProfile.normalizeAnthropicBase("https://proxy.example/v1"),
        )
    }

    @Test
    fun roundTripsLineCodecWithoutSecrets() {
        val profile = TextModelProfile.create(
            id = "work",
            name = "Work model",
            protocol = TextModelProtocol.OPENAI_COMPATIBLE,
            model = "gpt-4o-mini",
            endpoint = "https://api.openai.com/v1",
        )!!
        val decoded = TextModelProfile.decodeLines(profile.encodeLines())
        assertEquals(profile, decoded)
        assertEquals("text-model-work", profile.secretStorageKey())
    }

    @Test
    fun migratesProfilesJsonAndRejectsSecretsInCodec() {
        val profiles = listOf(
            TextModelProfile.create(
                id = "deepseek",
                name = "DeepSeek",
                protocol = TextModelProtocol.OPENAI_COMPATIBLE,
                model = "deepseek-chat",
                endpoint = "https://api.deepseek.com/chat/completions",
            )!!,
            TextModelProfile.create(
                id = "gemini",
                name = "Gemini",
                protocol = TextModelProtocol.GEMINI_NATIVE,
                model = "gemini-2.0-flash",
            )!!,
        )
        val json = TextModelProfile.encodeProfilesJson(profiles)
        assertEquals(profiles, TextModelProfile.decodeProfilesJson(json))
        assertNull(TextModelProfile.decodeLines("deepseek\nDeepSeek\nOPENAI_COMPATIBLE\ndeepseek-chat\nurl\nextra"))
    }
}