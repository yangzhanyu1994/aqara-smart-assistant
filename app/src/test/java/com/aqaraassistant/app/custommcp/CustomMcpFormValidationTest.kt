package com.aqaraassistant.app.custommcp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CustomMcpFormValidationTest {

    @Test
    fun rejectsNonHttpsUrl() {
        val result = CustomMcpFormValidation.validateUrl("http://example.com/mcp")
        assertNotNull(result)
        assertTrue(result.contains("https"))
    }

    @Test
    fun acceptsHttpsUrl() {
        assertNull(CustomMcpFormValidation.validateUrl("https://mcp.example.com/v1/mcp"))
    }

    @Test
    fun draftRequiresSecretForNewBearerServer() {
        val validation = CustomMcpFormValidation.validate(
            id = "mcp-test01",
            displayName = "Demo",
            endpointUrl = "https://example.com/mcp",
            transport = CustomMcpTransport.AUTO,
            authType = CustomMcpAuthType.BEARER,
            customHeaderName = "x-api-key",
            enabled = true,
            tools = emptyMap(),
            secretInput = "",
            editingExisting = false,
            clearSecret = false,
        )
        assertFalse(validation.canSave)
        assertNotNull(validation.secretError)
    }

    @Test
    fun allowsBlankSecretWhenEditingExisting() {
        val validation = CustomMcpFormValidation.validate(
            id = "mcp-test01",
            displayName = "Demo",
            endpointUrl = "https://example.com/mcp",
            transport = CustomMcpTransport.SSE,
            authType = CustomMcpAuthType.BEARER,
            customHeaderName = "x-api-key",
            enabled = true,
            tools = emptyMap(),
            secretInput = "",
            editingExisting = true,
            clearSecret = false,
        )
        assertTrue(validation.canSave)
        assertEquals(CustomMcpTransport.SSE, validation.profile?.transport)
    }

    @Test
    fun authAndTransportLabels() {
        assertEquals("Bearer Token", CustomMcpFormValidation.authTypeLabel(CustomMcpAuthType.BEARER))
        assertEquals("自动", CustomMcpFormValidation.transportLabel(CustomMcpTransport.AUTO))
    }
}