package com.aqaraassistant.app.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aqaraassistant.app.R
import com.aqaraassistant.app.update.AppUpdateFlowUiState
import com.aqaraassistant.app.update.AppUpdateManifest

@Composable
fun AppUpdateFlowOverlay(
    flow: AppUpdateFlowUiState,
    updateMessage: String?,
    onDismissConfirm: () -> Unit,
    onDismissLater: () -> Unit,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenBrowserDownload: (AppUpdateManifest) -> Unit,
    onRetryDownload: () -> Unit,
    onDismissFailed: () -> Unit,
    onOpenInstallPermissionSettings: () -> Unit,
    onDismissPermissionPrompt: () -> Unit,
) {
    when (flow) {
        AppUpdateFlowUiState.Idle -> Unit
        is AppUpdateFlowUiState.Confirm -> {
            AlertDialog(
                onDismissRequest = onDismissConfirm,
                title = { Text(stringResource(R.string.update_available, flow.manifest.version)) },
                text = {
                    Text(flow.manifest.notes.ifBlank { updateMessage.orEmpty() })
                },
                confirmButton = {
                    TextButton(onClick = {
                        onDismissConfirm()
                        onStartDownload()
                    }) {
                        Text(stringResource(R.string.update_install_now))
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        onDismissConfirm()
                        onDismissLater()
                    }) {
                        Text(stringResource(R.string.update_banner_later))
                    }
                },
            )
        }
        is AppUpdateFlowUiState.Downloading -> {
            val fraction = flow.progressFraction.coerceIn(0f, 1f)
            val percentLabel = if (flow.totalBytes != null && flow.totalBytes > 0L) {
                "${(fraction * 100).toInt()}%"
            } else {
                stringResource(R.string.update_download_progress_indeterminate)
            }
            AlertDialog(
                onDismissRequest = {},
                title = { Text(stringResource(R.string.update_downloading)) },
                text = {
                    Column(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.update_download_progress_fmt, percentLabel))
                        LinearProgressIndicator(
                            progress = { if (flow.totalBytes != null) fraction else 0f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp),
                        )
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = onCancelDownload) {
                        Text(stringResource(R.string.update_download_cancel))
                    }
                },
            )
        }
        is AppUpdateFlowUiState.Failed -> {
            val message = when (flow.kind) {
                AppUpdateFlowUiState.FailKind.HashMismatch ->
                    stringResource(R.string.update_hash_failed)
                AppUpdateFlowUiState.FailKind.Network ->
                    stringResource(R.string.update_download_failed)
                AppUpdateFlowUiState.FailKind.Cancelled ->
                    stringResource(R.string.update_download_cancelled)
            }
            AlertDialog(
                onDismissRequest = onDismissFailed,
                title = { Text(stringResource(R.string.update_download_failed_title)) },
                text = { Text(message) },
                confirmButton = {
                    TextButton(onClick = onRetryDownload) {
                        Text(stringResource(R.string.update_retry))
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        onOpenBrowserDownload(flow.manifest)
                    }) {
                        Text(stringResource(R.string.update_open_browser))
                    }
                },
            )
        }
        is AppUpdateFlowUiState.NeedInstallPermission -> {
            AlertDialog(
                onDismissRequest = onDismissPermissionPrompt,
                title = { Text(stringResource(R.string.update_install_permission_title)) },
                text = { Text(stringResource(R.string.update_install_permission_body)) },
                confirmButton = {
                    TextButton(onClick = onOpenInstallPermissionSettings) {
                        Text(stringResource(R.string.update_go_settings))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissPermissionPrompt) {
                        Text(stringResource(R.string.update_banner_later))
                    }
                },
            )
        }
    }
}