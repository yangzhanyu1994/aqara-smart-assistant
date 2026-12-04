package com.aqaraassistant.app.security

import kotlin.test.*

class GeminiTextCredentialTest {
    @Test fun validatesConfiguredModelAndDoesNotExposeKeyInDiagnostics() {
        val saved = assertNotNull(GeminiTextCredential.create("gemini-fixture", "key-placeholder"))
        val restored = assertNotNull(GeminiTextCredential.decode(saved.encode()))
        assertEquals("gemini-fixture", restored.model)
        assertFalse(restored.toString().contains(restored.key))
        assertNull(GeminiTextCredential.create("gemini-fixture/redirect", "key-placeholder"))
        assertNull(GeminiTextCredential.create("gemini-fixture", "key\nheader:value"))
        assertNull(GeminiTextCredential.decode("gemini-fixture\nkey\nextra"))
    }
}
