package com.aqaraassistant.app.settings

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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.aqaraassistant.app.R
import com.aqaraassistant.app.model.TextModelBuiltinProfiles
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
    onSave: (TextModelProfile, apiKey: String) -> Unit,
) {
    if (request == null) return
    val existing = request.existing
    val builtinDeepSeek = existing?.id == TextModelBuiltinProfiles.DEEPSEEK_ID
    var name by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
    var protocol by remember(existing) { mutableStateOf(existing?.protocol ?: TextModelProtocol.OPENAI_COMPATIBLE) }
    var endpoint by remember(existing) {
        mutableStateOf(
            existing?.endpoint.orEmpty().ifBlank {
                when (existing?.protocol ?: TextModelProtocol.OPENAI_COMPATIBLE) {
                    TextModelProtocol.OPENAI_COMPATIBLE -> "https://api.deepseek.com"
                    TextModelProtocol.ANTHROPIC -> "https://api.anthropic.com"
                    TextModelProtocol.GEMINI_NATIVE -> ""
                }
            },
        )
    }
    var model by remember(existing) { mutableStateOf(existing?.model.orEmpty().ifBlank { "deepseek-chat" }) }
    var apiKey by remember(existing) { mutableStateOf("") }
  AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) stringResource(R.string.custom_models_add) else existing.name) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.field_display_name)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                if (!builtinDeepSeek) {
                    Text(stringResource(R.string.section_custom_models))
                    TextButton(onClick = { protocol = TextModelProtocol.OPENAI_COMPATIBLE }) {
                        Text(stringResource(R.string.protocol_openai))
                    }
                    TextButton(onClick = { protocol = TextModelProtocol.ANTHROPIC }) {
                        Text(stringResource(R.string.protocol_anthropic))
                    }
                    TextButton(onClick = { protocol = TextModelProtocol.GEMINI_NATIVE }) {
                        Text(stringResource(R.string.protocol_gemini))
                    }
                }
                if (protocol != TextModelProtocol.GEMINI_NATIVE) {
                    OutlinedTextField(
                        value = endpoint,
                        onValueChange = { endpoint = it },
                        label = { Text(stringResource(R.string.field_base_url)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                }
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text(stringResource(R.string.field_model_id)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text(stringResource(R.string.field_api_key)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && model.isNotBlank() &&
                    (apiKey.isNotBlank() || existing != null),
                onClick = {
                    val id = existing?.id ?: "p${UUID.randomUUID().toString().replace("-", "").take(12)}"
                    val profile = TextModelProfile.create(id, name.trim(), protocol, model.trim(), endpoint.trim())
                        ?: return@TextButton
                    onSave(profile, apiKey.trim())
                },
            ) { Text(stringResource(R.string.action_save_local)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}