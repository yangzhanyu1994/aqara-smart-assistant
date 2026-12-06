package com.aqaraassistant.app.security

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AqaraCredentialPasteTest {
    @Test
    fun acceptsOfficialMcpJsonAndPlainText() {
        val config = """
            {"mcpServers":{"aqara":{"url":"https://agent.aqara.com/open/mcp",
            "headers":{"Authorization":"Bearer FixtureKey"}}}}
        """.trimIndent()
        val labeled = """
            aqara_api_key: FixtureKey
            aqara_mcp_url: https://agent.aqara.com/open/mcp/
        """.trimIndent()
        val plain = "https://agent.aqara.com/open/mcp Bearer FixtureKey"
        for (input in listOf(config, labeled, plain)) {
            assertEquals("FixtureKey", AqaraCredentialPaste.parse(input)?.token)
        }
    }

    @Test
    fun retainsOnlyThePublicOfficialUrlWhenBackgrounded() {
        val official = "https://agent.aqara.com/open/mcp"
        val draft = """{"url":"$official","headers":{"Authorization":"Bearer FixtureKey"}}"""
        assertEquals(official, AqaraCredentialPaste.officialUrlInDraft(draft))
        assertNull(AqaraCredentialPaste.parse(official))
        assertNull(AqaraCredentialPaste.officialUrlInDraft("$official?secret=FixtureKey"))
    }

    @Test
    fun rejectsMissingKeysAndOtherEndpoints() {
        for (input in listOf(
            "https://agent.aqara.com/open/mcp",
            "https://agent.aqara.com/login FixtureKey",
            "https://agent.aqara.com.example.invalid/open/mcp FixtureKey",
            "https://agent.aqara.com/open/mcp?target=elsewhere FixtureKey",
            "https://agent.aqara.com/open/mcp Bearer two words",
        )) {
            assertNull(AqaraCredentialPaste.parse(input))
        }
    }
}
