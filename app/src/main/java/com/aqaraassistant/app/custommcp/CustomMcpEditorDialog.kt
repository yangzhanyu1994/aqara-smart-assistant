package com.aqaraassistant.app.custommcp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.aqaraassistant.app.R
import com.aqaraassistant.app.settings.ClearEditorSecretOnBackground
import com.aqaraassistant.app.settings.ConfirmSettingsDraftDiscard
import com.aqaraassistant.app.settings.isSettingsHttpsEndpoint
import com.aqaraassistant.app.settings.rememberEditorProtection

@Composable
internal fun CustomMcpEditorDialog(
    initial: CustomMcpServerProfile?,
    onDismiss: () -> Unit,
    onSave: (CustomMcpServerProfile, String?, (Boolean) -> Unit) -> Unit,
    onRemove: (() -> Unit)? = null,
) {
    val id = remember(initial) { initial?.id ?: CustomMcpServerProfile.newId() }
    val initialName = initial?.displayName.orEmpty()
    val initialUrl = initial?.endpointUrl.orEmpty()
    val initialHeader = initial?.customHeaderName ?: "x-api-key"
    val initialAuth = initial?.authType ?: CustomMcpAuthType.NONE
    val initialTransport = initial?.transport ?: CustomMcpTransport.STREAMABLE_HTTP
    var name by remember(initial) { mutableStateOf(initialName) }
    var url by remember(initial) { mutableStateOf(initialUrl) }
    var secret by remember(initial) { mutableStateOf("") }
    var headerName by remember(initial) { mutableStateOf(initialHeader) }
    var authType by remember(initial) { mutableStateOf(initialAuth) }
    var confirmingRemove by remember(initial) { mutableStateOf(false) }
    val protection = rememberEditorProtection()
    ClearEditorSecretOnBackground { secret = "" }
    val dirty = name != initialName || url != initialUrl || headerName != initialHeader ||
        authType != initialAuth || secret.isNotEmpty()
    val exit = { protection.requestExit(dirty, onDismiss) }
    val needsSecret = authType != CustomMcpAuthType.NONE
    val keepSecret = initial != null && url.trim() == initialUrl && authType == initialAuth &&
        (authType != CustomMcpAuthType.CUSTOM_HEADER || headerName.trim().equals(initialHeader, ignoreCase = true))
    val profile = CustomMcpServerProfile.create(
        id = id,
        displayName = name.trim().ifBlank { "MCP" },
        endpointUrl = url.trim(),
        transport = initialTransport,
        authType = authType,
        customHeaderName = headerName.trim(),
        enabled = initial?.enabled ?: true,
        tools = initial?.tools.orEmpty(),
    )?.takeIf { isSettingsHttpsEndpoint(it.endpointUrl) }

    AlertDialog(
        onDismissRequest = exit,
        properties = DialogProperties(dismissOnClickOutside = false, securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(initial?.displayName ?: stringResource(R.string.custom_mcp_add_service)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth(), enabled = !protection.saving, singleLine = true,
                    label = { Text(stringResource(R.string.field_display_name)) },
                )
                OutlinedTextField(
                    url, {
                        url = it
                        secret = ""
                    }, Modifier.fillMaxWidth(), enabled = !protection.saving, singleLine = true,
                    label = { Text(stringResource(R.string.editor_mcp_url)) },
                )
                Text(stringResource(R.string.editor_mcp_transport))
                Text(stringResource(R.string.editor_mcp_auth))
                CustomMcpAuthType.entries.forEach { option ->
                    val label = stringResource(when (option) {
                        CustomMcpAuthType.NONE -> R.string.editor_mcp_auth_none
                        CustomMcpAuthType.BEARER -> R.string.editor_mcp_auth_bearer
                        CustomMcpAuthType.CUSTOM_HEADER -> R.string.editor_mcp_auth_header
                    })
                    TextButton(enabled = !protection.saving, onClick = {
                        if (authType != option) {
                            authType = option
                            secret = ""
                        }
                    }) {
                        Text(if (authType == option) "✓ $label" else label)
                    }
                }
                if (authType == CustomMcpAuthType.CUSTOM_HEADER) {
                    OutlinedTextField(
                        headerName, {
                            headerName = it
                            secret = ""
                        }, Modifier.fillMaxWidth(),
                        enabled = !protection.saving, singleLine = true,
                        label = { Text(stringResource(R.string.editor_mcp_header)) },
                    )
                }
                if (needsSecret) {
                    OutlinedTextField(
                        secret, { secret = it }, Modifier.fillMaxWidth(), enabled = !protection.saving, singleLine = true,
                        label = { Text(stringResource(R.string.editor_mcp_secret)) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        supportingText = {
                            if (keepSecret) Text(stringResource(R.string.editor_keep_saved_secret))
                        },
                    )
                }
                if (profile == null && url.isNotBlank()) Text(stringResource(R.string.editor_invalid_mcp))
                if (protection.saveFailed) Text(stringResource(R.string.editor_save_failed))
                if (onRemove != null) {
                    TextButton(enabled = !protection.saving, onClick = { confirmingRemove = true }) {
                        Text(stringResource(R.string.editor_remove_mcp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !protection.saving && profile != null && (!needsSecret || keepSecret || secret.isNotBlank()),
                onClick = {
                    val valid = profile ?: return@TextButton
                    protection.save(onDismiss) { done ->
                        onSave(valid, secret.trim().takeIf { needsSecret && it.isNotEmpty() }, done)
                    }
                },
            ) { Text(stringResource(if (protection.saving) R.string.editor_saving else R.string.action_save_local)) }
        },
        dismissButton = {
            TextButton(enabled = !protection.saving, onClick = exit) { Text(stringResource(R.string.action_cancel)) }
        },
    )
    ConfirmSettingsDraftDiscard(protection, onDismiss)
    if (confirmingRemove && onRemove != null) {
        val cancelRemove = { confirmingRemove = false }
        AlertDialog(
            onDismissRequest = cancelRemove,
            title = { Text(stringResource(R.string.editor_remove_mcp_title)) },
            confirmButton = { TextButton(onClick = onRemove) { Text(stringResource(R.string.editor_remove)) } },
            dismissButton = {
                TextButton(onClick = cancelRemove) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}
