package com.aqaraassistant.app.custommcp

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aqaraassistant.app.R

@Composable
fun CustomMcpEditorDialog(
    initial: CustomMcpServerProfile?,
    onDismiss: () -> Unit,
    onSave: (CustomMcpServerProfile, String?) -> Unit,
    onRemove: (() -> Unit)? = null,
) {
    var name by remember(initial) { mutableStateOf(initial?.displayName.orEmpty()) }
    var url by remember(initial) { mutableStateOf(initial?.endpointUrl.orEmpty()) }
    var secret by remember(initial) { mutableStateOf("") }
    var headerName by remember(initial) { mutableStateOf(initial?.customHeaderName ?: "x-api-key") }
    var authType by remember(initial) { mutableStateOf(initial?.authType ?: CustomMcpAuthType.NONE) }
    var transport by remember(initial) { mutableStateOf(initial?.transport ?: CustomMcpTransport.STREAMABLE_HTTP) }

    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(if (initial == null) stringResource(R.string.custom_mcp_add_service) else name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it }, label = { Text("名称") })
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(url, { url = it }, label = { Text("HTTPS URL") })
                Spacer(Modifier.height(8.dp))
                Text("传输：${transport.name}（SSE 与 Streamable HTTP 均走 HTTPS MCP）")
                Spacer(Modifier.height(8.dp))
                Text("鉴权方式")
                CustomMcpAuthType.entries.forEach { option ->
                    TextButton(onClick = { authType = option }) {
                        Text(if (authType == option) "✓ ${option.name}" else option.name)
                    }
                }
                if (authType == CustomMcpAuthType.CUSTOM_HEADER) {
                    OutlinedTextField(headerName, { headerName = it }, label = { Text("Header 名") })
                }
                if (authType != CustomMcpAuthType.NONE) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(secret, { secret = it }, label = { Text("凭据（加密存本机）") }, visualTransformation = PasswordVisualTransformation())
                }
            }
        },
        confirmButton = {
            TextButton(enabled = url.trim().startsWith("https://", ignoreCase = true), onClick = {
                val id = initial?.id ?: CustomMcpServerProfile.newId()
                val profile = CustomMcpServerProfile.create(
                    id = id,
                    displayName = name.ifBlank { "MCP" },
                    endpointUrl = url.trim(),
                    transport = transport,
                    authType = authType,
                    customHeaderName = headerName,
                    enabled = initial?.enabled ?: true,
                    tools = initial?.tools ?: emptyMap(),
                ) ?: return@TextButton
                onSave(profile, secret.takeIf { it.isNotBlank() })
            }) { Text(stringResource(R.string.action_save_local)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
    if (onRemove != null) {
        // second row via confirm — keep minimal; remove from long-press future
    }
}