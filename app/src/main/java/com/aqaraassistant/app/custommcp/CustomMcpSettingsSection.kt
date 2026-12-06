package com.aqaraassistant.app.custommcp

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aqaraassistant.app.R
import com.aqaraassistant.app.settings.CollapsibleSettingsSection
import com.aqaraassistant.app.settings.CollapsibleSectionState
import com.aqaraassistant.app.settings.SettingAction
import com.aqaraassistant.app.settings.SettingRow
import com.aqaraassistant.app.settings.SettingText
import com.aqaraassistant.app.settings.V3SettingsUiState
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
    ) {
        SettingText(stringResource(R.string.custom_mcp_stdio_note), 12, 17, color = palette.secondaryText)
        Spacer(Modifier.height(8.dp))
        SettingAction(stringResource(R.string.custom_mcp_add_service), stringResource(R.string.custom_mcp_add_blank_hint)) {
            onEditServer(null)
        }
        SettingAction(stringResource(R.string.custom_mcp_add_exa_preset), stringResource(R.string.custom_mcp_exa_hint)) {
            onAddExaPreset()
        }
        for (server in uiState.customMcpServers) {
            Spacer(Modifier.height(6.dp))
            val statusSubtitle = buildString {
                append(if (server.enabled) "已启用" else "已停用")
                uiState.customMcpMessages[server.id]?.let { append(" · ").append(it.take(72)) }
            }
            SettingRow(
                server.displayName,
                statusSubtitle,
                ready = server.enabled,
                onClick = { onEditServer(server) },
            )
            SettingRow(
                stringResource(R.string.custom_mcp_enabled_toggle),
                if (server.enabled) "ON" else "OFF",
                ready = server.enabled,
                onClick = { onToggleServer(server.id, !server.enabled) },
            )
            SettingAction(
                stringResource(R.string.custom_mcp_test_connection),
                if (uiState.customMcpBusyId == server.id) {
                    stringResource(R.string.custom_mcp_testing)
                } else {
                    uiState.customMcpMessages[server.id] ?: stringResource(R.string.custom_mcp_test_hint)
                },
                onClick = { onTestServer(server.id) }.takeUnless { uiState.customMcpBusyId != null },
            )
            val discovered = uiState.customMcpDiscovered[server.id].orEmpty()
            if (discovered.isNotEmpty()) {
                SettingText(stringResource(R.string.custom_mcp_tools_header), 13, 18, color = palette.secondaryText)
                for (tool in discovered) {
                    val enabled = server.tools[tool.name] == true
                    SettingRow(
                        tool.name,
                        tool.description.take(80).ifBlank { "—" },
                        ready = enabled,
                        onClick = { onToggleTool(server.id, tool.name, !enabled) },
                    )
                }
            }
        }
    }
}

@Composable
fun rememberCustomMcpEditorState(): CustomMcpEditorState = remember { CustomMcpEditorState() }

class CustomMcpEditorState {
    var open by mutableStateOf(false)
    var editing: CustomMcpServerProfile? by mutableStateOf(null)
}