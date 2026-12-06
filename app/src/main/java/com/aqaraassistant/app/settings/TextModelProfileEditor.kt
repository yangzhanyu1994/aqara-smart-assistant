package com.aqaraassistant.app.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.aqaraassistant.app.R
import com.aqaraassistant.app.model.TextModelProfile
import com.aqaraassistant.app.model.TextModelProtocol
import java.util.UUID

data class TextModelEditorRequest(
    val existing: TextModelProfile? = null,
)

@Composable
internal fun TextModelProfileEditorDialog(
    request: TextModelEditorRequest?,
    onDismiss: () -> Unit,
    hasSavedKey: Boolean,
    onSave: (TextModelProfile, apiKey: String?, onResult: (Boolean) -> Unit) -> Unit,
) {
    if (request == null) return
    val existing = request.existing
    val initialName = existing?.name.orEmpty()
    val initialProtocol = existing?.protocol ?: TextModelProtocol.OPENAI_COMPATIBLE
    val initialEndpoint = existing?.endpoint ?: "https://api.deepseek.com"
    val initialModel = existing?.model ?: "deepseek-chat"
    val id = remember(existing) { existing?.id ?: "p" + UUID.randomUUID().toString().replace("-", "").take(12) }
    var name by remember(existing) { mutableStateOf(initialName) }
    var protocol by remember(existing) { mutableStateOf(initialProtocol) }
    var endpoint by remember(existing) { mutableStateOf(initialEndpoint) }
    var model by remember(existing) { mutableStateOf(initialModel) }
    var apiKey by remember(existing) { mutableStateOf("") }
    val protection = rememberEditorProtection()
    ClearEditorSecretOnBackground { apiKey = "" }
    val dirty = name != initialName || protocol != initialProtocol || endpoint != initialEndpoint ||
        model != initialModel || apiKey.isNotEmpty()
    val exit = { protection.requestExit(dirty, onDismiss) }
    val effectiveEndpoint = if (protocol == TextModelProtocol.GEMINI_NATIVE) "" else endpoint.trim()
    val profile = TextModelProfile.create(id, name.trim(), protocol, model.trim(), effectiveEndpoint)
        ?.takeIf { protocol == TextModelProtocol.GEMINI_NATIVE || isSettingsHttpsEndpoint(effectiveEndpoint) }
    val keepKey = hasSavedKey && existing != null && profile?.protocol == existing.protocol &&
        profile.endpoint == existing.endpoint

    AlertDialog(
        onDismissRequest = exit,
        properties = DialogProperties(dismissOnClickOutside = false, securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(if (existing == null) stringResource(R.string.custom_models_add) else existing.name) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    enabled = !protection.saving,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.field_display_name)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                TextModelProtocol.entries.forEach { option ->
                    val label = stringResource(option.labelResource)
                    TextButton(enabled = !protection.saving, onClick = {
                        if (option != protocol) {
                            protocol = option
                            apiKey = ""
                        }
                    }) {
                        Text(if (protocol == option) "✓ $label" else label)
                    }
                }
                if (protocol != TextModelProtocol.GEMINI_NATIVE) {
                    OutlinedTextField(
                        value = endpoint,
                        enabled = !protection.saving,
                        onValueChange = {
                            endpoint = it
                            apiKey = ""
                        },
                        label = { Text(stringResource(R.string.field_base_url)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                }
                OutlinedTextField(
                    value = model,
                    enabled = !protection.saving,
                    onValueChange = { model = it },
                    label = { Text(stringResource(R.string.field_model_id)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = apiKey,
                    enabled = !protection.saving,
                    onValueChange = { apiKey = it },
                    label = { Text(stringResource(R.string.field_api_key)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    supportingText = {
                        if (keepKey) Text(stringResource(R.string.editor_keep_saved_secret))
                    },
                )
                if (profile == null && name.isNotBlank() && model.isNotBlank()) {
                    Text(stringResource(R.string.editor_invalid_model))
                }
                if (protection.saveFailed) Text(stringResource(R.string.editor_save_failed))
            }
        },
        confirmButton = {
            TextButton(
                enabled = !protection.saving && profile != null && (keepKey || apiKey.isNotBlank()),
                onClick = {
                    val valid = profile ?: return@TextButton
                    protection.save(onDismiss) { done ->
                        onSave(valid, apiKey.trim().takeIf(String::isNotEmpty), done)
                    }
                },
            ) { Text(stringResource(if (protection.saving) R.string.editor_saving else R.string.action_save_local)) }
        },
        dismissButton = {
            TextButton(enabled = !protection.saving, onClick = exit) { Text(stringResource(R.string.action_cancel)) }
        },
    )
    ConfirmSettingsDraftDiscard(protection, onDismiss)
}

internal val TextModelProtocol.labelResource: Int
    get() = when (this) {
        TextModelProtocol.OPENAI_COMPATIBLE -> R.string.protocol_openai
        TextModelProtocol.ANTHROPIC -> R.string.protocol_anthropic
        TextModelProtocol.GEMINI_NATIVE -> R.string.protocol_gemini
    }
