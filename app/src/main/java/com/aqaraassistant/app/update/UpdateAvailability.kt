package com.aqaraassistant.app.update

/** Derives update UI purely from manifest vs installed [currentVersionCode] (no sticky dismiss flags). */
object UpdateAvailability {
    const val CHECK_INTERVAL_MS: Long = 6L * 60L * 60L * 1000L

    fun isManifestUrlConfigured(url: String): Boolean =
        url.isNotBlank() && url.startsWith("https://")

    fun hasNewerVersion(manifest: AppUpdateManifest?, currentVersionCode: Int): Boolean =
        manifest != null && manifest.versionCode > currentVersionCode

    fun shouldShowHomeBanner(
        manifest: AppUpdateManifest?,
        currentVersionCode: Int,
        dismissedThisSession: Boolean,
    ): Boolean = hasNewerVersion(manifest, currentVersionCode) && !dismissedThisSession

    fun shouldShowAboutBadge(manifest: AppUpdateManifest?, currentVersionCode: Int): Boolean =
        hasNewerVersion(manifest, currentVersionCode)
}