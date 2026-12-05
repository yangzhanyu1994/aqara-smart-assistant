package com.aqaraassistant.app.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import java.io.File

class AppUpdateFlowTransitionsTest {

    private val manifest = AppUpdateManifest(
        version = "1.0.5",
        versionCode = 7,
        apkUrl = "https://github.com/o/r/releases/download/v1/a.apk",
        sha256 = "b".repeat(64),
    )

    @Test
    fun readyWithoutInstallPermissionNeedsSettings() {
        val file = File("/tmp/fake.apk")
        val state = AppUpdateFlowTransitions.afterDownloadResult(
            manifest,
            ApkDownloadResult.Ready(file, manifest),
            canInstall = false,
        )
        val need = assertIs<AppUpdateFlowUiState.NeedInstallPermission>(state)
        assertEquals(file, need.apkFile)
    }

    @Test
    fun hashMismatchShowsFailed() {
        val state = AppUpdateFlowTransitions.afterDownloadResult(
            manifest,
            ApkDownloadResult.HashMismatch,
            canInstall = true,
        )
        assertEquals(
            AppUpdateFlowUiState.FailKind.HashMismatch,
            (state as AppUpdateFlowUiState.Failed).kind,
        )
    }

    @Test
    fun permissionGrantedClearsNeedState() {
        val pending = AppUpdateFlowUiState.NeedInstallPermission(manifest, File("x"))
        assertEquals(
            AppUpdateFlowUiState.Idle,
            AppUpdateFlowTransitions.afterInstallPermissionGranted(pending),
        )
    }
}