package com.aqaraassistant.app.custommcp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject

class CustomMcpModelsTest {

    @Test
    fun profilesRoundTripJson() {
        val profile = CustomMcpServerProfile.create(
            id = "mcp-exa-demo",
            displayName = "Exa",
            endpointUrl = "https://mcp.exa.ai/mcp",
            transport = CustomMcpTransport.STREAMABLE_HTTP,
            authType = CustomMcpAuthType.CUSTOM_HEADER,
            customHeaderName = "x-api-key",
            enabled = true,
            tools = mapOf("web_search_exa" to true),
        )
        assertNotNull(profile)
        val json = CustomMcpServerProfile.encodeProfilesJson(listOf(profile!!))
        val decoded = CustomMcpServerProfile.decodeProfilesJson(json)
        assertEquals(1, decoded.size)
        assertEquals(profile.id, decoded[0].id)
        assertEquals(profile.tools, decoded[0].tools)
    }

    @Test
    fun toolNamePrefixAvoidsCollision() {
        val profile = CustomMcpServerProfile(
            id = "mcp-exa-demo",
            displayName = "Exa",
            endpointUrl = "https://mcp.exa.ai/mcp",
            tools = mapOf("web_search_exa" to true),
        )
        val llmName = CustomMcpToolNaming.prefixedLlmToolName(profile, "web_search_exa")
        assertTrue(llmName.startsWith("mcp_exa_demo__"))
        val parsed = CustomMcpToolNaming.parsePrefixedName(llmName)
        assertNotNull(parsed)
        assertEquals("mcp_exa_demo", parsed.first)
        assertEquals("web_search_exa", parsed.second)
    }

    @Test
    fun llmBridgeProducesDefinitionsForEnabledTools() {
        val profile = CustomMcpServerProfile(
            id = "srv1",
            displayName = "Test",
            endpointUrl = "https://example.com/mcp",
            enabled = true,
            tools = mapOf("search" to true, "disabled_tool" to false),
        )
        val schema = buildJsonObject { }
        val defs = CustomMcpLlmBridge.toLlmDefinitions(
            listOf(profile),
            mapOf(CustomMcpLlmBridge.schemaKey("srv1", "search") to schema),
        )
        assertEquals(1, defs.size)
        assertTrue(defs[0].name.contains("__search"))
    }
}