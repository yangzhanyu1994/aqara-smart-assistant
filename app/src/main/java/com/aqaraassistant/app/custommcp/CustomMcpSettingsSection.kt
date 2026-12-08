package com.aqaraassistant.app.custommcp

import android.util.Log
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqaraassistant.app.R
import com.aqaraassistant.app.settings.CollapsibleSettingsSection
import com.aqaraassistant.app.settings.CollapsibleSectionState
import com.aqaraassistant.app.settings.SettingAction
import com.aqaraassistant.app.settings.SettingText
import com.aqaraassistant.app.settings.V3SettingsUiState
import com.aqaraassistant.app.settings.settingsGlass
import com.aqaraassistant.designsystem.LocalV3Glass

@Composable
internal fun CustomMcpSettingsBlock(
    uiState: V3SettingsUiState,
    fold: CollapsibleSectionState,
    onEditServer: (CustomMcpServerProfile?) -> Unit,
    onTestServer: (String) -> Unit,
    onToggleServer: (String, Boolean) -> Unit,
    onToggleTool: (String, String, Boolean) -> Unit,
    onAddExaPreset: () -> Unit,
) {
    val palette = LocalV3Glass.current
    val anyReady = uiState.customMcpServers.any { it.enabled && it.tools.any { e -> e.value } }
    CollapsibleSettingsSection(
        sectionKey = "custom_mcp",
        title = stringResource(R.string.section_custom_mcp),
        summary = stringResource(R.string.section_custom_mcp_summary),
        ready = anyReady,
        state = fold,
        animated = false,
    ) {
        SettingText(stringResource(R.string.custom_mcp_stdio_note), 12, 17, color = palette.secondaryText)
        Spacer(Modifier.height(8.dp))
        AddCustomMcpRow(onClick = {
            Log.i("AqaraCi", "custom-mcp-add")
            onEditServer(null)
        })
        SettingAction(stringResource(R.string.custom_mcp_add_exa_preset), stringResource(R.string.custom_mcp_exa_hint)) {
            onAddExaPreset()
        }
        for (server in uiState.customMcpServers) {
            Spacer(Modifier.height(8.dp))
            CustomMcpServerCard(
                server = server,
                statusLine = buildCustomMcpStatusLine(server, uiState),
                busy = uiState.customMcpBusyId == server.id,
                needsCredential = serverNeedsCredential(server, uiState),
                onOpenEditor = { onEditServer(server) },
                onToggleEnabled = { onToggleServer(server.id, it) },
            )
            val discovered = uiState.customMcpDiscovered[server.id].orEmpty()
            if (discovered.isNotEmpty()) {
                SettingText(stringResource(R.string.custom_mcp_tools_header), 13, 18, color = palette.secondaryText)
                for (tool in discovered) {
                    val enabled = server.tools[tool.name] == true
                    CustomMcpToolToggleRow(
                        title = tool.name,
                        subtitle = tool.description.take(80).ifBlank { "—" },
                        enabled = enabled,
                        onToggle = { onToggleTool(server.id, tool.name, !enabled) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AddCustomMcpRow(onClick: () -> Unit) {
    val palette = LocalV3Glass.current
    // Same order as the section header, whose taps do open the section: test tag,
    // then clickable, then padding. The tag becomes a resource-id because the
    // parent card already sets testTagsAsResourceId.
    Box(
        Modifier
            .fillMaxWidth()
            .testTag("settings_add_custom_mcp")
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            stringResource(R.string.custom_mcp_add_service),
            color = palette.onGlass,
            fontSize = 15.sp,
        )
    }
}

@Composable
private fun CustomMcpServerCard(
    server: CustomMcpServerProfile,
    statusLine: String,
    busy: Boolean,
    needsCredential: Boolean,
    onOpenEditor: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .settingsGlass(18.dp)
            .clickable(role = Role.Button, onClick = onOpenEditor)
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SettingText(server.displayName, 15, 21)
            SettingText(
                when {
                    busy -> "正在测试连接…"
                    needsCredential -> "$statusLine · 需要鉴权凭据"
                    else -> statusLine
                },
                12,
                17,
            )
        }
        Switch(
            checked = server.enabled,
            onCheckedChange = onToggleEnabled,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun CustomMcpToolToggleRow(
    title: String,
    subtitle: String,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .settingsGlass(16.dp)
            .clickable(role = Role.Switch, onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            SettingText(title, 14, 20)
            SettingText(subtitle, 11, 16)
        }
        Switch(checked = enabled, onCheckedChange = { onToggle() })
    }
}

private fun buildCustomMcpStatusLine(server: CustomMcpServerProfile, uiState: V3SettingsUiState): String {
    val base = if (server.enabled) "已启用" else "已停用"
    val test = uiState.customMcpMessages[server.id]?.take(64)
    return if (test.isNullOrBlank()) base else "$base · $test"
}

private fun serverNeedsCredential(server: CustomMcpServerProfile, uiState: V3SettingsUiState): Boolean =
    server.authType != CustomMcpAuthType.NONE && server.id !in uiState.customMcpSecretConfigured

@Composable
fun rememberCustomMcpEditorState(): CustomMcpEditorState = remember { CustomMcpEditorState() }

class CustomMcpEditorState {
    var open by mutableStateOf(false)
    var editing: CustomMcpServerProfile? by mutableStateOf(null)
}