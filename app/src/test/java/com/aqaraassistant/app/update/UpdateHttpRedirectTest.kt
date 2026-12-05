package com.aqaraassistant.app.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UpdateHttpRedirectTest {

    @Test
    fun followsAbsoluteLocation() {
        val next = UpdateHttpRedirect.resolveNextUrl(
            "https://github.com/o/r/releases/download/v1/app.apk",
            302,
            "https://objects.githubusercontent.com/github-production-release-asset-2e65be/abc?token=xyz",
        )
        assertEquals(
            "https://objects.githubusercontent.com/github-production-release-asset-2e65be/abc?token=xyz",
            next,
        )
    }

    @Test
    fun followsRelativeLocation() {
        val next = UpdateHttpRedirect.resolveNextUrl(
            "https://example.com/path/file.apk",
            301,
            "/other.bin",
        )
        assertEquals("https://example.com/other.bin", next)
    }

    @Test
    fun nonRedirectReturnsNull() {
        assertNull(UpdateHttpRedirect.resolveNextUrl("https://x.com/a", 200, "/b"))
        assertNull(UpdateHttpRedirect.resolveNextUrl("https://x.com/a", 302, null))
    }
}