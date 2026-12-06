package com.aqaraassistant.app.custommcp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CustomMcpDedupeTest {
    @Test
    fun dedupeKeepsFirstOfSameUrlAndAuth() {
        val a = CustomMcpServerProfile(
            id = "a",
            displayName = "Exa 1",
            endpointUrl = "https://mcp.exa.ai/mcp",
            authType = CustomMcpAuthType.NONE,
        )
        val b = a.copy(id = "b", displayName = "Exa dup")
        val kept = CustomMcpServerProfile.dedupeLoaded(listOf(a, b))
        assertEquals(1, kept.size)
        assertEquals("a", kept.single().id)
    }

    @Test
    fun exaPresetUsesNoAuth() {
        val preset = CustomMcpServerProfile.exaSearchPreset()
        assertEquals(CustomMcpAuthType.NONE, preset.authType)
        assertEquals("exa-search", preset.id)
        assertTrue(CustomMcpServerProfile.matchesExaPreset(preset))
    }
}