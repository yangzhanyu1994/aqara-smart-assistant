package com.aqaraassistant.app.settings

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.aqaraassistant.app.R
import java.net.URI

@Composable
internal fun ClearEditorSecretOnBackground(clear: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentClear by rememberUpdatedState(clear)
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) currentClear()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

internal class SettingsEditorProtection {
    var confirmingDiscard by mutableStateOf(false)
    var saving by mutableStateOf(false)
        private set
    var saveFailed by mutableStateOf(false)
        private set

    fun requestExit(dirty: Boolean, onDismiss: () -> Unit) {
        if (saving) return
        if (dirty) confirmingDiscard = true else onDismiss()
    }

    fun save(onDismiss: () -> Unit, write: ((Boolean) -> Unit) -> Unit) {
        if (saving) return
        saving = true
        saveFailed = false
        write { success ->
            saving = false
            if (success) onDismiss() else saveFailed = true
        }
    }
}

@Composable
internal fun rememberEditorProtection() = remember { SettingsEditorProtection() }

@Composable
internal fun ConfirmSettingsDraftDiscard(protection: SettingsEditorProtection, onDiscard: () -> Unit) {
    if (!protection.confirmingDiscard) return
    val keepEditing = { protection.confirmingDiscard = false }
    AlertDialog(
        onDismissRequest = keepEditing,
        title = { Text(stringResource(R.string.editor_discard_title)) },
        confirmButton = {
            TextButton(onClick = onDiscard) { Text(stringResource(R.string.editor_discard)) }
        },
        dismissButton = {
            TextButton(onClick = keepEditing) { Text(stringResource(R.string.editor_keep_editing)) }
        },
    )
}

internal fun isSettingsHttpsEndpoint(value: String): Boolean {
    val uri = runCatching { URI(value) }.getOrNull() ?: return false
    return uri.scheme == "https" && !uri.host.isNullOrBlank() &&
        uri.rawUserInfo == null && uri.rawFragment == null && uri.port in -1..65535
}
