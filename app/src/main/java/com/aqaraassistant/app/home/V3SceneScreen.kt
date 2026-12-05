package com.aqaraassistant.app.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqaraassistant.app.R
import com.aqaraassistant.app.automation.AiSceneDraft
import com.aqaraassistant.app.automation.AutomationAiDraft
import com.aqaraassistant.app.automation.AutomationTriggerKind
import com.aqaraassistant.app.automation.LocalAutomationRule
import com.aqaraassistant.app.settings.CollapsibleSettingsSection
import com.aqaraassistant.app.settings.MemoryGraphHubSection
import com.aqaraassistant.app.settings.rememberCollapsibleSectionState
import com.aqaraassistant.app.storage.AiAutomationRule
import com.aqaraassistant.app.storage.AiCustomScene
import com.aqaraassistant.app.storage.MemoryGraphTriple
import com.aqaraassistant.designsystem.LocalV3Glass
import com.aqaraassistant.designsystem.V3Destination

internal data class V3SceneItem(val id: String, val name: String)

internal sealed interface V3SceneUiState {
    data object AwaitingCatalog : V3SceneUiState
    data object Loading : V3SceneUiState
    data object ConfirmedEmpty : V3SceneUiState
    data class Failed(val message: String) : V3SceneUiState
    data class Ready(
        val scenes: List<V3SceneItem>,
        val runningSceneId: String? = null,
        val feedback: String? = null,
    ) : V3SceneUiState
}

private sealed interface HubSceneTile {
    data class Aqara(val item: V3SceneItem, val running: Boolean) : HubSceneTile
    data class LocalAi(val scene: AiCustomScene) : HubSceneTile
}

internal fun sceneShortLabel(name: String): String {
    val t = name.trim()
    if (t.isEmpty()) return "场景"
    if (t.length <= 4) return t
    val noSpace = t.replace(Regex("\\s+"), "")
    if (noSpace.length <= 4) return noSpace
    return noSpace.take(4) + "…"
}

@Composable
internal fun V3SceneScreen(
    state: V3SceneUiState,
    onBack: () -> Unit,
    onSelectDestination: (V3Destination) -> Unit,
    modifier: Modifier = Modifier,
    highContrast: Boolean = false,
    canLoad: Boolean = false,
    onLoad: () -> Unit = {},
    onRunScene: (V3SceneItem) -> Unit = {},
    aiScenes: List<AiCustomScene> = emptyList(),
    legacyAiAutomations: List<AiAutomationRule> = emptyList(),
    phoneAutomations: List<LocalAutomationRule> = emptyList(),
    sensorAutomations: List<LocalAutomationRule> = emptyList(),
    memoryTriples: List<MemoryGraphTriple> = emptyList(),
    aiFeedback: String? = null,
    onRunAiScene: (AiCustomScene) -> Unit = {},
    onDeleteAiScene: (String) -> Unit = {},
    onToggleLegacyAutomation: (String, Boolean) -> Unit = { _, _ -> },
    onRunLegacyAutomationNow: (AiAutomationRule) -> Unit = {},
    onDeleteLegacyAutomation: (String) -> Unit = {},
    onTogglePhoneAutomation: (String, Boolean) -> Unit = { _, _ -> },
    onDeletePhoneAutomation: (String) -> Unit = {},
    onRunPhoneAutomationNow: (LocalAutomationRule) -> Unit = {},
    onToggleSensorAutomation: (String, Boolean) -> Unit = { _, _ -> },
    onDeleteSensorAutomation: (String) -> Unit = {},
    onRunSensorAutomationNow: (LocalAutomationRule) -> Unit = {},
    onAddMemoryTriple: (String, String, String, String, String) -> Unit = { _, _, _, _, _ -> },
    onUpdateMemoryTriple: (String, String, String, String, String, String) -> Unit = { _, _, _, _, _, _ -> },
    onDeleteMemoryTriple: (String) -> Unit = {},
    onClearMemoryGraph: () -> Unit = {},
    aiSceneBusy: Boolean = false,
    aiSceneDraft: AiSceneDraft? = null,
    onDismissAiSceneDraft: () -> Unit = {},
    onConfirmAiSceneDraft: () -> Unit = {},
    onGenerateAiScene: (String) -> Unit = {},
    phoneAutoBusy: Boolean = false,
    phoneAutoDraft: AutomationAiDraft? = null,
    onDismissPhoneAutoDraft: () -> Unit = {},
    onConfirmPhoneAutoDraft: () -> Unit = {},
    onGeneratePhoneAutomation: (String) -> Unit = {},
    sensorAutoBusy: Boolean = false,
    sensorAutoDraft: AutomationAiDraft? = null,
    onDismissSensorAutoDraft: () -> Unit = {},
    onConfirmSensorAutoDraft: () -> Unit = {},
    onGenerateSensorAutomation: (String) -> Unit = {},
    onManualCreatePhoneAutomation: () -> Unit = {},
    onManualCreateSensorAutomation: () -> Unit = {},
    manualAutomationEditor: ManualAutomationEditorState? = null,
    onDismissManualAutomationEditor: () -> Unit = {},
    onSaveManualAutomationRule: (LocalAutomationRule) -> Unit = {},
    onTrialManualAutomationRule: (LocalAutomationRule) -> Unit = {},
    onEditLocalAutomation: (LocalAutomationRule) -> Unit = {},
    defaultGeofenceLat: Double? = null,
    defaultGeofenceLon: Double? = null,
) {
    val palette = LocalV3Glass.current
    val fold = rememberCollapsibleSectionState()
    var aiSceneInput by remember { mutableStateOf("") }
    var phoneAutoInput by remember { mutableStateOf("") }
    var sensorAutoInput by remember { mutableStateOf("") }

    Box(modifier.fillMaxSize().background(palette.baseBg)) {
        if (!highContrast) {
            val room = painterResource(R.drawable.v3_room)
            Image(
                room, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(10.dp, BlurredEdgeTreatment.Unbounded),
            )
            Box(Modifier.fillMaxSize().background(palette.roomScrim))
        }
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start = 22.dp, end = 22.dp, top = 20.dp, bottom = 16.dp),
            ) {
                Box(
                    Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onBack),
                    contentAlignment = Alignment.CenterStart,
                ) { V3Text(stringResource(R.string.hub_back), 14, 20) }
                Spacer(Modifier.height(8.dp))
                V3Text(stringResource(R.string.hub_title), 28, 38)
                V3Text(stringResource(R.string.hub_subtitle), 13, 18, color = palette.secondaryText)
                Spacer(Modifier.height(16.dp))

                val banner = aiFeedback?.takeIf { it.isNotBlank() }
                    ?: (state as? V3SceneUiState.Ready)?.feedback?.takeIf { it.isNotBlank() }
                if (banner != null) {
                    Box(
                        Modifier.fillMaxWidth().homeGlass(16.dp, highContrast)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        V3Text(banner, 13, 18, color = if (palette.isDark) Color(0xFFC5E9F4) else Color(0xFF0E6B4C))
                    }
                    Spacer(Modifier.height(12.dp))
                }

                val hubSectionGap = 10.dp

                // 1) Scenes grid
                HubFlatGlassSection(
                    title = stringResource(R.string.hub_section_scenes),
                    highContrast = highContrast,
                    titleTrailing = {
                        TextButton(
                            onClick = onLoad,
                            enabled = canLoad && state != V3SceneUiState.Loading,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 32.dp),
                        ) {
                            Text(
                                stringResource(R.string.hub_scenes_reload),
                                fontSize = 12.sp,
                                maxLines = 1,
                            )
                        }
                    },
                ) {
                    val tiles = buildList {
                        if (state is V3SceneUiState.Ready) {
                            state.scenes.forEach { add(HubSceneTile.Aqara(it, state.runningSceneId == it.id)) }
                        }
                        aiScenes.forEach { add(HubSceneTile.LocalAi(it)) }
                    }
                    when {
                        state == V3SceneUiState.Loading -> V3Text(stringResource(R.string.hub_scenes_loading), 13, 18, color = palette.secondaryText)
                        tiles.isEmpty() -> V3Text(stringResource(R.string.hub_scenes_empty), 12, 16, color = palette.secondaryText)
                        else -> SceneGrid(tiles, highContrast, onRunScene, onRunAiScene, state is V3SceneUiState.Ready && (state as V3SceneUiState.Ready).runningSceneId != null)
                    }
                }
                Spacer(Modifier.height(hubSectionGap))

                // 2) Memory graph
                HubFlatGlassSection(
                    title = stringResource(R.string.hub_section_memory),
                    highContrast = highContrast,
                ) {
                    MemoryGraphHubSection(
                        triples = memoryTriples,
                        onAddTriple = onAddMemoryTriple,
                        onUpdateTriple = onUpdateMemoryTriple,
                        onDeleteTriple = onDeleteMemoryTriple,
                        onClearAll = onClearMemoryGraph,
                    )
                }
                Spacer(Modifier.height(hubSectionGap))

                // 3) AI local scenes (collapsed by default)
                CollapsibleSettingsSection(
                    sectionKey = "hub_ai_scene",
                    title = stringResource(R.string.hub_section_ai_scene),
                    summary = stringResource(R.string.hub_section_ai_scene_summary, aiScenes.size),
                    ready = aiScenes.isNotEmpty(),
                    state = fold,
                ) {
                    V3Text(stringResource(R.string.hub_ai_scene_hint), 12, 16, color = palette.secondaryText)
                    OutlinedTextField(
                        value = aiSceneInput,
                        onValueChange = { aiSceneInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(stringResource(R.string.hub_ai_scene_placeholder)) },
                        minLines = 2,
                    )
                    TextButton(
                        onClick = { if (aiSceneInput.isNotBlank()) onGenerateAiScene(aiSceneInput.trim()) },
                        enabled = !aiSceneBusy && aiSceneInput.isNotBlank(),
                    ) {
                        Text(if (aiSceneBusy) stringResource(R.string.hub_ai_generating) else stringResource(R.string.hub_ai_generate))
                    }
                    AiSceneRuleList(aiScenes, onRunAiScene, onDeleteAiScene, highContrast)
                }
                Spacer(Modifier.height(hubSectionGap))

                // 4) Phone automations (collapsed by default)
                CollapsibleSettingsSection(
                    sectionKey = "hub_phone_auto",
                    title = stringResource(R.string.hub_section_phone_auto),
                    summary = stringResource(
                        R.string.hub_section_phone_auto_summary,
                        phoneAutomations.size + legacyAiAutomations.size,
                    ),
                    ready = phoneAutomations.isNotEmpty() || legacyAiAutomations.isNotEmpty(),
                    state = fold,
                ) {
                    TextButton(onClick = onManualCreatePhoneAutomation) {
                        Text(stringResource(R.string.hub_manual_create_automation))
                    }
                    V3Text(stringResource(R.string.hub_phone_auto_disclaimer), 12, 16, color = palette.secondaryText)
                    OutlinedTextField(
                        value = phoneAutoInput,
                        onValueChange = { phoneAutoInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(stringResource(R.string.hub_phone_auto_placeholder)) },
                        minLines = 2,
                    )
                    TextButton(
                        onClick = { if (phoneAutoInput.isNotBlank()) onGeneratePhoneAutomation(phoneAutoInput.trim()) },
                        enabled = !phoneAutoBusy && phoneAutoInput.isNotBlank(),
                    ) {
                        Text(if (phoneAutoBusy) stringResource(R.string.hub_ai_generating) else stringResource(R.string.hub_ai_generate))
                    }
                    legacyAiAutomations.forEach { rule ->
                        LegacyAutomationRow(rule, onToggleLegacyAutomation, onRunLegacyAutomationNow, onDeleteLegacyAutomation, highContrast)
                    }
                    phoneAutomations.forEach { rule ->
                        LocalAutomationRow(rule, onTogglePhoneAutomation, onRunPhoneAutomationNow, onDeletePhoneAutomation, onEditLocalAutomation, highContrast)
                    }
                }
                Spacer(Modifier.height(hubSectionGap))

                // 5) Sensor linkage (collapsed by default)
                CollapsibleSettingsSection(
                    sectionKey = "hub_sensor_auto",
                    title = stringResource(R.string.hub_section_sensor_auto),
                    summary = stringResource(R.string.hub_section_sensor_auto_summary, sensorAutomations.size),
                    ready = sensorAutomations.isNotEmpty(),
                    state = fold,
                ) {
                    TextButton(onClick = onManualCreateSensorAutomation) {
                        Text(stringResource(R.string.hub_manual_create_automation))
                    }
                    V3Text(stringResource(R.string.automation_disclaimer), 12, 16, color = palette.secondaryText)
                    OutlinedTextField(
                        value = sensorAutoInput,
                        onValueChange = { sensorAutoInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(stringResource(R.string.hub_sensor_auto_placeholder)) },
                        minLines = 2,
                    )
                    TextButton(
                        onClick = { if (sensorAutoInput.isNotBlank()) onGenerateSensorAutomation(sensorAutoInput.trim()) },
                        enabled = !sensorAutoBusy && sensorAutoInput.isNotBlank(),
                    ) {
                        Text(if (sensorAutoBusy) stringResource(R.string.hub_ai_generating) else stringResource(R.string.hub_ai_generate))
                    }
                    sensorAutomations.forEach { rule ->
                        LocalAutomationRow(rule, onToggleSensorAutomation, onRunSensorAutomationNow, onDeleteSensorAutomation, onEditLocalAutomation, highContrast)
                    }
                }
            }
            HomeNavigation(onSelectDestination, highContrast, Modifier.align(Alignment.CenterHorizontally))
        }
    }

    aiSceneDraft?.let { draft ->
        DraftDialog(
            title = stringResource(R.string.hub_ai_scene_preview),
            draftName = draft.scene?.name,
            error = draft.parseError,
            warnings = draft.warnings,
            onDismiss = onDismissAiSceneDraft,
            onConfirm = onConfirmAiSceneDraft,
            enabled = draft.scene != null && draft.parseError == null,
        )
    }
    phoneAutoDraft?.let { draft ->
        DraftDialog(
            title = stringResource(R.string.automation_preview_title),
            draftName = draft.rule?.name,
            error = draft.parseError,
            warnings = draft.warnings,
            onDismiss = onDismissPhoneAutoDraft,
            onConfirm = onConfirmPhoneAutoDraft,
            enabled = draft.rule != null && draft.parseError == null,
        )
    }
    sensorAutoDraft?.let { draft ->
        DraftDialog(
            title = stringResource(R.string.automation_preview_title),
            draftName = draft.rule?.name,
            error = draft.parseError,
            warnings = draft.warnings,
            onDismiss = onDismissSensorAutoDraft,
            onConfirm = onConfirmSensorAutoDraft,
            enabled = draft.rule != null && draft.parseError == null,
        )
    }
    manualAutomationEditor?.let { editorState ->
        V3ManualAutomationEditorDialog(
            state = editorState,
            defaultGeofenceLat = defaultGeofenceLat,
            defaultGeofenceLon = defaultGeofenceLon,
            onDismiss = onDismissManualAutomationEditor,
            onSave = onSaveManualAutomationRule,
            onTrialRun = onTrialManualAutomationRule,
        )
    }
}

@Composable
private fun HubFlatGlassSection(
    title: String,
    highContrast: Boolean,
    modifier: Modifier = Modifier,
    titleTrailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val palette = LocalV3Glass.current
    Column(
        modifier
            .fillMaxWidth()
            .homeGlass(16.dp, highContrast)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                modifier = Modifier.weight(1f),
                color = palette.onGlass,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 18.sp,
            )
            titleTrailing?.invoke()
        }
        content()
    }
}

@Composable
private fun SceneGrid(
    tiles: List<HubSceneTile>,
    highContrast: Boolean,
    onRunAqara: (V3SceneItem) -> Unit,
    onRunAi: (AiCustomScene) -> Unit,
    anyRunning: Boolean,
) {
    val palette = LocalV3Glass.current
    tiles.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { tile ->
                val label = when (tile) {
                    is HubSceneTile.Aqara -> sceneShortLabel(tile.item.name)
                    is HubSceneTile.LocalAi -> sceneShortLabel(tile.scene.name)
                }
                val enabled = when (tile) {
                    is HubSceneTile.Aqara -> !anyRunning
                    is HubSceneTile.LocalAi -> true
                }
                Box(
                    Modifier
                        .weight(1f)
                        .height(48.dp)
                        .homeGlass(12.dp, highContrast)
                        .then(
                            if (enabled) {
                                Modifier.clickable(role = Role.Button) {
                                    when (tile) {
                                        is HubSceneTile.Aqara -> onRunAqara(tile.item)
                                        is HubSceneTile.LocalAi -> onRunAi(tile.scene)
                                    }
                                }
                            } else Modifier,
                        )
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        color = palette.onGlass,
                        fontSize = 16.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun AiSceneRuleList(
    scenes: List<AiCustomScene>,
    onRun: (AiCustomScene) -> Unit,
    onDelete: (String) -> Unit,
    highContrast: Boolean,
) {
    if (scenes.isEmpty()) return
    val palette = LocalV3Glass.current
    scenes.forEach { scene ->
        Row(
            Modifier.fillMaxWidth().homeGlass(14.dp, highContrast).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).clickable { onRun(scene) }) {
                V3Text(scene.name, 14, 20, maxLines = 1)
                V3Text(scene.actions.joinToString("；") { it.summary() }, 11, 15, color = palette.secondaryText, maxLines = 2)
            }
            TextButton(onClick = { onDelete(scene.id) }) { Text(stringResource(R.string.action_remove)) }
        }
    }
}

@Composable
private fun LegacyAutomationRow(
    rule: AiAutomationRule,
    onToggle: (String, Boolean) -> Unit,
    onRun: (AiAutomationRule) -> Unit,
    onDelete: (String) -> Unit,
    highContrast: Boolean,
) {
    RuleRowShell(rule.name, "${rule.timeHHmm} · ${if (rule.repeatDaily) "每天" else "一次"}", rule.enabled, highContrast, onToggle = { onToggle(rule.id, it) }, onRun = { onRun(rule) }, onDelete = { onDelete(rule.id) })
}

@Composable
private fun LocalAutomationRow(
    rule: LocalAutomationRule,
    onToggle: (String, Boolean) -> Unit,
    onRun: (LocalAutomationRule) -> Unit,
    onDelete: (String) -> Unit,
    onEdit: (LocalAutomationRule) -> Unit,
    highContrast: Boolean,
) {
    val detail = when (rule.trigger.kind) {
        AutomationTriggerKind.TIME -> rule.trigger.time?.let { "${it.hour}:${it.minute.toString().padStart(2, '0')}" }.orEmpty()
        AutomationTriggerKind.BLUETOOTH -> rule.trigger.bluetooth?.displayName.orEmpty()
        AutomationTriggerKind.WIFI -> rule.trigger.wifi?.ssid.orEmpty()
        AutomationTriggerKind.GEOFENCE -> "Geo"
        AutomationTriggerKind.AQARA_SENSOR -> rule.trigger.sensor?.deviceName.orEmpty()
    }
    RuleRowShell(
        rule.name,
        detail,
        rule.enabled,
        highContrast,
        onToggle = { onToggle(rule.id, it) },
        onRun = { onRun(rule) },
        onDelete = { onDelete(rule.id) },
        onEdit = { onEdit(rule) },
    )
}

@Composable
private fun RuleRowShell(
    name: String,
    detail: String,
    enabled: Boolean,
    highContrast: Boolean,
    onToggle: (Boolean) -> Unit,
    onRun: () -> Unit,
    onDelete: () -> Unit,
    onEdit: (() -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth().homeGlass(14.dp, highContrast).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                V3Text(name, 14, 20, maxLines = 1)
                V3Text(detail, 11, 15, color = LocalV3Glass.current.secondaryText)
            }
            Switch(checked = enabled, onCheckedChange = onToggle)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            onEdit?.let { edit ->
                TextButton(onClick = edit) { Text(stringResource(R.string.manual_editor_edit)) }
            }
            TextButton(onClick = onRun) { Text(stringResource(R.string.automation_run_now)) }
            TextButton(onClick = onDelete) { Text(stringResource(R.string.action_remove)) }
        }
    }
}

@Composable
private fun DraftDialog(
    title: String,
    draftName: String?,
    error: String?,
    warnings: List<String>,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    enabled: Boolean,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                error?.let { Text(it) }
                draftName?.let { Text(it, fontWeight = FontWeight.SemiBold) }
                warnings.forEach { Text("⚠ $it") }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = enabled) {
                Text(stringResource(R.string.automation_preview_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
