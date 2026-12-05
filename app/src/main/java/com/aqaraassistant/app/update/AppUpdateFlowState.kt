package com.aqaraassistant.app.update

import java.io.File

sealed interface AppUpdateFlowUiState {
    data object Idle : AppUpdateFlowUiState

    data class Confirm(val manifest: AppUpdateManifest) : AppUpdateFlowUiState

    data class Downloading(
        val manifest: AppUpdateManifest,
        val progressFraction: Float,
        val bytesRead: Long,
        val totalBytes: Long?,
    ) : AppUpdateFlowUiState

    enum class FailKind { Network, HashMismatch, Cancelled }

    data class Failed(
        val manifest: AppUpdateManifest,
        val kind: FailKind,
    ) : AppUpdateFlowUiState

    data class NeedInstallPermission(
        val manifest: AppUpdateManifest,
        val apkFile: File,
    ) : AppUpdateFlowUiState
}

/** Pure transitions for unit tests. */
object AppUpdateFlowTransitions {
    fun afterDownloadResult(
        manifest: AppUpdateManifest,
        result: ApkDownloadResult,
        canInstall: Boolean,
    ): AppUpdateFlowUiState = when (result) {
        ApkDownloadResult.Cancelled -> AppUpdateFlowUiState.Failed(manifest, AppUpdateFlowUiState.FailKind.Cancelled)
        ApkDownloadResult.HashMismatch -> AppUpdateFlowUiState.Failed(manifest, AppUpdateFlowUiState.FailKind.HashMismatch)
        ApkDownloadResult.NetworkError -> AppUpdateFlowUiState.Failed(manifest, AppUpdateFlowUiState.FailKind.Network)
        is ApkDownloadResult.Ready -> if (canInstall) {
            AppUpdateFlowUiState.Idle
        } else {
            AppUpdateFlowUiState.NeedInstallPermission(manifest, result.file)
        }
    }

    fun afterInstallPermissionGranted(state: AppUpdateFlowUiState): AppUpdateFlowUiState =
        if (state is AppUpdateFlowUiState.NeedInstallPermission) AppUpdateFlowUiState.Idle else state
}