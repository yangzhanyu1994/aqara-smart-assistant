package com.aqaraassistant.app.update

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UpdateAvailabilityTest {

    private val sample = AppUpdateManifest(
        version = "1.0.3",
        versionCode = 5,
        apkUrl = "https://cdn.example.com/app.apk",
        sha256 = "a".repeat(64),
        notes = "fixes",
    )

    @Test
    fun bannerWhenRemoteNewer() {
        assertTrue(UpdateAvailability.shouldShowHomeBanner(sample, 4, dismissedThisSession = false))
    }

    @Test
    fun noBannerWhenUpToDate() {
        assertFalse(UpdateAvailability.hasNewerVersion(sample, 5))
        assertFalse(UpdateAvailability.shouldShowHomeBanner(sample, 5, false))
    }

    @Test
    fun sessionDismissHidesBannerOnly() {
        assertFalse(UpdateAvailability.shouldShowHomeBanner(sample, 4, dismissedThisSession = true))
        assertTrue(UpdateAvailability.shouldShowAboutBadge(sample, 4))
    }

    @Test
    fun manifestUrlMustBeHttps() {
        assertFalse(UpdateAvailability.isManifestUrlConfigured(""))
        assertFalse(UpdateAvailability.isManifestUrlConfigured("http://x.com/m.json"))
        assertTrue(UpdateAvailability.isManifestUrlConfigured("https://x.com/m.json"))
    }
}