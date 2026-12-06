package com.aqaraassistant.app.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TextModelBuiltinProfilesTest {

    @Test
    fun ensureBuiltinAddsDeepSeekWithoutRemovingCustomProfiles() {
        val custom = TextModelProfile.create(
            id = "work",
            name = "Work",
            protocol = TextModelProtocol.OPENAI_COMPATIBLE,
            model = "gpt-4o-mini",
            endpoint = "https://api.openai.com/v1",
        )!!
        val ensured = TextModelBuiltinProfiles.ensureBuiltinProfiles(listOf(custom))
        assertEquals(2, ensured.size)
        assertEquals(TextModelBuiltinProfiles.DEEPSEEK_ID, ensured.first().id)
        assertEquals(custom, ensured[1])
    }

    @Test
    fun defaultActiveFallsBackToDeepSeekWhenStoredActiveMissing() {
        val custom = TextModelProfile.create(
            id = "work",
            name = "Work",
            protocol = TextModelProtocol.OPENAI_COMPATIBLE,
            model = "gpt-4o-mini",
            endpoint = "https://api.openai.com/v1",
        )!!
        val profiles = TextModelBuiltinProfiles.ensureBuiltinProfiles(listOf(custom))
        assertEquals(
            TextModelBuiltinProfiles.DEEPSEEK_ID,
            TextModelBuiltinProfiles.resolveActiveTextModelId(profiles, storedActiveId = "missing"),
        )
        assertEquals("work", TextModelBuiltinProfiles.resolveActiveTextModelId(profiles, storedActiveId = "work"))
    }

    @Test
    fun deepSeekBuiltinIsNotDeletableMarker() {
        assertTrue(TextModelBuiltinProfiles.isBuiltinProfileId("deepseek"))
        assertFalse(TextModelBuiltinProfiles.isBuiltinProfileId("work"))
    }
}