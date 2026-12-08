package com.aqaraassistant.app.custommcp

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.aqaraassistant.app.R

@Composable
fun CustomMcpEditorDialog(
    initial: CustomMcpServerProfile?,
    editingHasStoredSecret: Boolean,
    busy: Boolean,
    testMessage: String?,
    discoveredTools: List<CustomMcpDiscoveredTool>,
    toolEnables: Map<String, Boolean>,
    onToggleDiscoveredTool: (String, Boolean) -> Unit,
    onDismiss: () -> Unit,
    onSave: (CustomMcpServerProfile, secret: String?, clearSecret: Boolean) -> Unit,
    onRemove: (() -> Unit)? = null,
    onTestConnection: (() -> Unit)? = null,
) {
    var name by remember(initial) { mutableStateOf(initial?.displayName.orEmpty()) }
    var url by remember(initial) { mutableStateOf(initial?.endpointUrl.orEmpty()) }
    var secret by remember(initial) { mutableStateOf("") }
    var showSecret by remember(initial) { mutableStateOf(false) }
    var clearSecret by remember(initial) { mutableStateOf(false) }
    var headerName by remember(initial) { mutableStateOf(initial?.customHeaderName ?: "x-api-key") }
    var authType by remember(initial) { mutableStateOf(initial?.authType ?: CustomMcpAuthType.NONE) }
    var transport by remember(initial) {
        mutableStateOf(initial?.transport ?: CustomMcpTransport.AUTO)
    }
    var confirmDelete by remember { mutableStateOf(false) }
    android.util.Log.i("AqaraCi", "mcp-dialog-enter null=${initial == null}")
    BackHandler(onBack = onDismiss)

    val validation = remember(name, url, headerName, authType, transport, secret, clearSecret, initial) {
        CustomMcpFormValidation.validate(
            id = initial?.id ?: CustomMcpServerProfile.newId(),
            displayName = name,
            endpointUrl = url,
            transport = transport,
            authType = authType,
            customHeaderName = headerName,
            enabled = initial?.enabled ?: true,
            tools = initial?.tools ?: emptyMap(),
            secretInput = secret,
            editingExisting = initial != null,
            clearSecret = clearSecret,
        )
    }

    // Drawn in the settings window. A separate AlertDialog window was composed
    // after the add-row click and never showed up in the emulator accessibility tree.
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x99000000))
                .clickable(onClick = onDismiss),
        )
        Column(
            Modifier
                .align(Alignment.Center)
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .background(Color.White)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Text(if (initial == null) stringResource(R.string.custom_mcp_add_service) else name.ifBlank { "MCP" })
            Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称") },
                    modifier = Modifier.fillMaxWidth(),
                    isError = validation.nameError != null,
                    supportingText = validation.nameError?.let { { Text(it) } },
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("HTTPS URL") },
                    modifier = Modifier.fillMaxWidth(),
                    isError = validation.urlError != null,
                    supportingText = validation.urlError?.let { { Text(it) } },
                    singleLine = true,
                )
                Spacer(Modifier.height(12.dp))
                Text("传输")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CustomMcpTransport.entries.forEach { mode ->
                        FilterChip(
                            selected = transport == mode,
                            onClick = { transport = mode },
                            label = { Text(CustomMcpFormValidation.transportLabel(mode)) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("鉴权")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CustomMcpAuthType.entries.forEach { mode ->
                        FilterChip(
                            selected = authType == mode,
                            onClick = { authType = mode },
                            label = { Text(CustomMcpFormValidation.authTypeLabel(mode)) },
                        )
                    }
                }
                if (authType == CustomMcpAuthType.CUSTOM_HEADER) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = headerName,
                        onValueChange = { headerName = it },
                        label = { Text("Header 名") },
                        modifier = Modifier.fillMaxWidth(),
                        isError = validation.headerError != null,
                        supportingText = validation.headerError?.let { { Text(it) } },
                        singleLine = true,
                    )
                }
                if (authType != CustomMcpAuthType.NONE) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = secret,
                        onValueChange = { secret = it; clearSecret = false },
                        label = {
                            Text(
                                if (initial != null && editingHasStoredSecret) "凭据（已保存，留空保持不变）"
                                else "凭据（加密存本机）",
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        isError = validation.secretError != null,
                        supportingText = validation.secretError?.let { { Text(it) } },
                        singleLine = true,
                        visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = { showSecret = !showSecret }) {
                            Text(if (showSecret) "隐藏凭据" else "显示凭据")
                        }
                        if (initial != null && editingHasStoredSecret) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("清除已保存凭据")
                                Switch(checked = clearSecret, onCheckedChange = { clearSecret = it })
                            }
                        }
                    }
                }
                if (busy) {
                    Spacer(Modifier.height(8.dp))
                    Text("正在测试连接并发现工具…")
                }
                testMessage?.let { msg ->
                    Spacer(Modifier.height(8.dp))
                    Text(msg)
                }
                if (discoveredTools.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.custom_mcp_tools_header))
                    for (tool in discoveredTools) {
                        val enabled = toolEnables[tool.name] == true
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(tool.name)
                                Text(tool.description.take(80).ifBlank { "—" })
                            }
                            Switch(
                                checked = enabled,
                                onCheckedChange = { onToggleDiscoveredTool(tool.name, it) },
                            )
                        }
                    }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (onTestConnection != null && initial != null) {
                    TextButton(enabled = !busy, onClick = onTestConnection) {
                        Text(stringResource(R.string.custom_mcp_test_connection))
                    }
                }
                if (onRemove != null) {
                    TextButton(onClick = { confirmDelete = true }) { Text("删除") }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
                TextButton(
                    enabled = validation.canSave && !busy,
                    onClick = {
                        val profile = validation.profile ?: return@TextButton
                        val secretOut = secret.trim().takeIf { it.isNotEmpty() }
                        onSave(profile, secretOut, clearSecret)
                    },
                ) { Text(if (busy) "保存中…" else stringResource(R.string.action_save_local)) }
            }
        }
    }
    if (confirmDelete && onRemove != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除第三方 MCP？") },
            text = { Text("将移除本机配置与加密凭据，不影响远端服务。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onRemove()
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}