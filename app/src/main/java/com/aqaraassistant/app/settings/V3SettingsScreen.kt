package com.aqaraassistant.app.settings

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.content.Intent
import android.provider.Settings
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.VisualTransformation
import com.aqaraassistant.app.R
import com.aqaraassistant.app.security.AqaraCredentialPaste
import com.aqaraassistant.app.model.TextModelProfile
import com.aqaraassistant.app.permissions.AppPermissionKind
import com.aqaraassistant.app.permissions.AppPermissionStatus
import com.aqaraassistant.app.storage.AppLanguagePreference
import com.aqaraassistant.app.storage.HiddenDeviceRecord
import com.aqaraassistant.app.storage.MemoryGraphTriple
import com.aqaraassistant.app.storage.ThemePreference
import com.aqaraassistant.app.storage.VoicePreferences
import com.aqaraassistant.designsystem.LocalV3Glass
import com.aqaraassistant.designsystem.V3Destination
import com.aqaraassistant.designsystem.V3Glass
import host.LocalExecutionEntry
import host.LocalExecutionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mcp.AqaraCatalogHome
import skills.LocalSkillCatalog
import skills.LocalSkillImportResult
import skills.LocalSkillInspection
import java.io.IOException
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class V3CredentialStatus(internal val label: String) {
    NotConfigured("未配置"),
    SavedLocally("已保存到本机 · 未验证"),
    Verified("已验证"),
    Unavailable("凭据暂不可用"),
}

data class V3SettingsUiState(
    val homeLabel: String? = null,
    val aqara: V3CredentialStatus = V3CredentialStatus.NotConfigured,
    val textModelProfiles: List<TextModelProfile> = emptyList(),
    val activeTextModelId: String? = null,
    val textModelTestMessages: Map<String, String> = emptyMap(),
    val textModelStatusById: Map<String, V3CredentialStatus> = emptyMap(),
    val appLanguage: AppLanguagePreference = AppLanguagePreference.System,
    val autoUpdateEnabled: Boolean = true,
    val updateManifestUrl: String = "",
    val updateMessage: String? = null,
    val versionName: String = "",
    val versionCode: Int = 0,
    val aqaraConnectionHint: String? = null,
    val aqaraBusy: Boolean = false,
    val aqaraHomeChoices: List<AqaraCatalogHome> = emptyList(),
    val voiceStt: V3CredentialStatus = V3CredentialStatus.NotConfigured,
    val voiceTts: V3CredentialStatus = V3CredentialStatus.NotConfigured,
    val voicePrefs: VoicePreferences = VoicePreferences(),
    val voiceTestHint: String? = null,
    val hiddenDevices: List<HiddenDeviceRecord> = emptyList(),
    val memoryTriples: List<MemoryGraphTriple> = emptyList(),
    val manualExecutionEntries: List<LocalExecutionEntry> = emptyList(),
    val amapWebKeyConfigured: Boolean = false,
    val proactivePrefs: com.aqaraassistant.app.proactive.ProactiveIntelligencePrefs =
        com.aqaraassistant.app.proactive.ProactiveIntelligencePrefs(),
    val customMcpServers: List<com.aqaraassistant.app.custommcp.CustomMcpServerProfile> = emptyList(),
    val customMcpBusyId: String? = null,
    val customMcpMessages: Map<String, String> = emptyMap(),
    val customMcpDiscovered: Map<String, List<com.aqaraassistant.app.custommcp.CustomMcpDiscoveredTool>> = emptyMap(),
    val pendingUpdate: com.aqaraassistant.app.update.AppUpdateManifest? = null,
)

private enum class SettingsTab(val title: Int) {
    Overview(R.string.settings_title),
    Models(R.string.settings_page_models),
    Voice(R.string.settings_page_voice),
    Proactive(R.string.settings_page_proactive),
    Skills(R.string.settings_page_skills),
    HomeMcp(R.string.settings_page_connections),
    History(R.string.settings_page_history),
    Permissions(R.string.settings_page_permissions),
    Preferences(R.string.settings_page_preferences),
    About(R.string.settings_page_about),
}

private enum class Provider(val label: String) {
    Aqara("Aqara MCP"), VoiceStt("豆包实时语音识别"), VoiceTts("豆包流式语音合成"),
}

private val ExecutionTime = DateTimeFormatter.ofPattern("HH:mm")
private val UsableStatuses = setOf(V3CredentialStatus.SavedLocally, V3CredentialStatus.Verified)

@Composable
fun V3SettingsScreen(
    uiState: V3SettingsUiState,
    onSelectDestination: (V3Destination) -> Unit,
    onSaveAqara: (String, (Boolean) -> Unit) -> Unit,
    onRemoveAqara: () -> Unit,
    onSaveTextModelProfile: (TextModelProfile, String?, (Boolean) -> Unit) -> Unit,
    onRemoveTextModelProfile: (String) -> Unit,
    onSetActiveTextModel: (String) -> Unit,
    onTestTextModel: (String) -> Unit,
    onCheckForUpdate: () -> Unit,
    onInstallPendingUpdate: () -> Unit = {},
    onToggleAutoUpdate: (Boolean) -> Unit,
    onSetUpdateManifestUrl: (String) -> Unit,
    onSelectAppLanguage: (AppLanguagePreference) -> Unit,
    onPermissionAction: (AppPermissionKind) -> Unit,
    onSaveAmapWebKey: (String) -> Unit = {},
    onRemoveAmapWebKey: () -> Unit = {},
    onSaveVoiceStt: (String) -> Unit,
    onRemoveVoiceStt: () -> Unit,
    onSaveVoiceTts: (String) -> Unit,
    onRemoveVoiceTts: () -> Unit,
    modifier: Modifier = Modifier,
    onTestAqara: (() -> Unit)? = null,
    onChooseAqaraHome: (AqaraCatalogHome) -> Unit = {},
    onUnhideDevice: (String) -> Unit = {},
    onSelectSpeaker: (String) -> Unit = {},
    onToggleContinuousCall: (Boolean) -> Unit = {},
    onToggleAutoSpeak: (Boolean) -> Unit = {},
    onToggleAllowInterrupt: (Boolean) -> Unit = {},
    onCycleListenIdleTimeout: () -> Unit = {},
    onToggleProactiveIntelligence: (Boolean) -> Unit = {},
    onClearProactiveHistory: () -> Unit = {},
    onSelectThemeMode: (ThemePreference) -> Unit = {},
    onAddMemoryTriple: (String, String, String, String, String) -> Unit = { _, _, _, _, _ -> },
    onUpdateMemoryTriple: (String, String, String, String, String, String) -> Unit = { _, _, _, _, _, _ -> },
    onDeleteMemoryTriple: (String) -> Unit = {},
    onClearMemoryGraph: () -> Unit = {},
    onTestVoicePlayback: (() -> Unit)? = null,
    initialOpenHomeConnection: Boolean = false,
    permissionRefreshSeed: Int = 0,
    onSaveCustomMcpServer: (com.aqaraassistant.app.custommcp.CustomMcpServerProfile, String?, (Boolean) -> Unit) -> Unit,
    onRemoveCustomMcpServer: (String) -> Unit = {},
    onTestCustomMcpServer: (String) -> Unit = {},
    onToggleCustomMcpServer: (String, Boolean) -> Unit = { _, _ -> },
    onToggleCustomMcpTool: (String, String, Boolean) -> Unit = { _, _, _ -> },
    onAddCustomMcpExaPreset: () -> Unit = {},
    onOpenAutomationHub: (() -> Unit)? = null,
) {
    val palette = LocalV3Glass.current
    var selectedTab by rememberSaveable(initialOpenHomeConnection) {
        mutableStateOf(if (initialOpenHomeConnection) SettingsTab.HomeMcp else SettingsTab.Overview)
    }
    var pendingHome by remember { mutableStateOf<AqaraCatalogHome?>(null) }
    var editor by remember { mutableStateOf<Provider?>(null) }
    var skills by remember { mutableStateOf(LocalSkillCatalog()) }
    var skillNotice by remember { mutableStateOf<String?>(null) }
    var skillInspectionConfirm by remember { mutableStateOf(false) }
    var skillInspectionStatus by remember { mutableStateOf<String?>(null) }
    var skillImporting by remember { mutableStateOf(false) }
    val skillContext = LocalContext.current.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current
    var permRefreshTick by remember { mutableStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) permRefreshTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val permSnapshot = permRefreshTick + permissionRefreshSeed
    val skillScope = rememberCoroutineScope()
    val skillPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !skillImporting) {
            skillImporting = true
            skillNotice = null
            val previous = skills
            skillScope.launch {
                try {
                    when (val imported = withContext(Dispatchers.IO) { readSkillDocument(skillContext, uri, previous) }) {
                        is LocalSkillImportResult.Added -> {
                            skills = imported.catalog
                            skillNotice = "已加入只读目录，未执行技能。"
                        }
                        LocalSkillImportResult.Duplicate -> skillNotice = "此文档已加入目录。"
                        LocalSkillImportResult.Conflict -> skillNotice = "相同名称和版本已有不同文档，未覆盖。"
                        LocalSkillImportResult.Full -> skillNotice = "本次目录已达到上限。"
                        LocalSkillImportResult.Invalid -> skillNotice = "请选择符合格式的 UTF-8 SKILL.md（最多 32 KB）。"
                    }
                } finally {
                    skillImporting = false
                }
            }
        }
    }
    val selectedHome = pendingHome?.takeIf { it in uiState.aqaraHomeChoices }
    val onBack: () -> Unit = {
        editor = null
        skillInspectionConfirm = false
        if (selectedTab != SettingsTab.Overview) {
            selectedTab = SettingsTab.Overview
        } else {
            onSelectDestination(V3Destination.Home)
        }
    }
    BackHandler(enabled = editor == null && selectedHome == null && !skillInspectionConfirm, onBack = onBack)
    val overviewScroll = rememberScrollState()
    val pageScroll = androidx.compose.runtime.key(selectedTab) { rememberScrollState() }
    val overview = selectedTab == SettingsTab.Overview
    val scroll = if (overview) overviewScroll else pageScroll

    // Readiness calculation
    val workModelReady = com.aqaraassistant.app.readiness.AppSessionReadiness.workModelReady(
        uiState.textModelProfiles,
        uiState.activeTextModelId,
        uiState.textModelStatusById,
    )
    val sttReady = uiState.voiceStt in UsableStatuses
    val ttsReady = uiState.voiceTts in UsableStatuses
    val mcpReady = uiState.aqara == V3CredentialStatus.Verified
    val missingItems = buildList {
        if (!workModelReady) add(stringResource(R.string.settings_missing_work_model))
        if (!sttReady) add(stringResource(R.string.settings_missing_stt))
        if (!ttsReady) add(stringResource(R.string.settings_missing_tts))
        if (!mcpReady) add(stringResource(R.string.settings_missing_mcp))
    }
    val fold = rememberCollapsibleSectionState(initialOpenHomeConnection)
    var textModelEditor by remember { mutableStateOf<TextModelEditorRequest?>(null) }
    var pendingModelRemoval by remember { mutableStateOf<TextModelProfile?>(null) }
    var showWeChatQr by remember { mutableStateOf(false) }
    var customMcpEditorOpen by remember { mutableStateOf(false) }
    var customMcpEditor by remember {
        mutableStateOf<com.aqaraassistant.app.custommcp.CustomMcpServerProfile?>(null)
    }
    val allReady = missingItems.isEmpty()

    Box(modifier.fillMaxSize().background(palette.baseBg)) {
        val art = painterResource(R.drawable.v3_room)
        Image(
            art, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().blur(10.dp, BlurredEdgeTreatment.Unbounded),
        )
        Box(Modifier.fillMaxSize().background(palette.roomScrim))

        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            if (!overview) {
                TextButton(
                    onClick = onBack,
                    modifier = Modifier.padding(start = 8.dp, top = 4.dp),
                ) { SettingText("‹  " + stringResource(R.string.settings_back), 15, 21) }
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
                    .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 16.dp),
            ) {
                SettingText(stringResource(selectedTab.title), 28, 36)
                Spacer(Modifier.height(14.dp))
                if (overview) {
                    uiState.homeLabel?.let { SettingText(it, 13, 18, color = palette.secondaryText) }
                    Row(
                        Modifier.fillMaxWidth().settingsGlass(18.dp)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.size(12.dp).clip(CircleShape)
                                .background(if (allReady) Color(0xFF22C55E) else Color(0xFFEF4444)),
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            SettingText(
                                if (allReady) stringResource(R.string.settings_ready_title)
                                else stringResource(R.string.settings_incomplete_title, missingItems.size),
                                15, 20,
                            )
                            SettingText(
                                if (allReady) stringResource(R.string.settings_ready_detail)
                                else stringResource(R.string.settings_incomplete_missing, missingItems.joinToString(" · ")),
                                12, 17, color = palette.secondaryText,
                            )
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                }

                Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    when (selectedTab) {
                        SettingsTab.Overview -> {
                            val groups = listOf(
                                R.string.settings_group_assistant to listOf(
                                    SettingsTab.Models to (uiState.textModelProfiles.firstOrNull { it.id == uiState.activeTextModelId }?.name
                                        ?: stringResource(R.string.settings_no_work_model)),
                                    SettingsTab.Voice to stringResource(R.string.settings_voice_summary),
                                    SettingsTab.Proactive to stringResource(
                                        if (uiState.proactivePrefs.enabled) R.string.proactive_settings_enabled_summary
                                        else R.string.proactive_settings_disabled_summary,
                                    ),
                                    SettingsTab.Skills to stringResource(R.string.section_local_skills_summary),
                                ),
                                R.string.settings_group_home to listOf(
                                    SettingsTab.HomeMcp to (uiState.homeLabel ?: stringResource(R.string.settings_home_disconnected)),
                                    SettingsTab.History to stringResource(R.string.section_execution_history_summary),
                                ),
                                R.string.settings_group_system to listOf(
                                    SettingsTab.Permissions to stringResource(R.string.section_digital_assistant_summary),
                                    SettingsTab.Preferences to stringResource(R.string.section_theme),
                                    SettingsTab.About to uiState.versionName,
                                ),
                            )
                            for ((heading, entries) in groups) {
                                SettingText(stringResource(heading), 13, 18, color = palette.secondaryText)
                                Column(Modifier.fillMaxWidth().settingsGlass(18.dp)) {
                                    for ((page, summary) in entries) {
                                        SettingsOverviewRow(stringResource(page.title), summary) { selectedTab = page }
                                    }
                                    if (heading == R.string.settings_group_home && onOpenAutomationHub != null) {
                                        SettingsOverviewRow(
                                            stringResource(R.string.settings_open_automation_hub),
                                            stringResource(R.string.settings_open_automation_hub_summary),
                                            onOpenAutomationHub,
                                        )
                                    }
                                }
                            }
                        }
                        SettingsTab.Models -> {
                            CollapsibleSettingsSection(
                                sectionKey = "custom_models",
                                title = stringResource(R.string.section_custom_models),
                                summary = configuredSummary(workModelReady),
                                ready = workModelReady,
                                state = fold,
                            ) {
                                uiState.activeTextModelId?.let { activeId ->
                                    uiState.textModelProfiles.firstOrNull { it.id == activeId }?.let { active ->
                                        SettingRow(
                                            stringResource(R.string.custom_models_active, active.name),
                                            uiState.textModelStatusById[active.id]?.label.orEmpty(),
                                        )
                                    }
                                }
                                for (profile in uiState.textModelProfiles) {
                                    val ready = uiState.textModelStatusById[profile.id] in UsableStatuses
                                    SettingRow(
                                        profile.name,
                                        stringResource(profile.protocol.labelResource),
                                        ready = ready,
                                        onClick = { textModelEditor = TextModelEditorRequest(profile) },
                                    )
                                    if (ready) {
                                        SettingAction(
                                            stringResource(R.string.custom_models_set_active),
                                            "",
                                            { onSetActiveTextModel(profile.id) }
                                                .takeIf { uiState.activeTextModelId != profile.id },
                                        )
                                        SettingAction(
                                            stringResource(R.string.custom_models_test),
                                            "",
                                            { onTestTextModel(profile.id) },
                                        )
                                    }
                                    uiState.textModelTestMessages[profile.id]?.let { SettingText(it, 13, 18) }
                                    if (uiState.textModelStatusById[profile.id] != V3CredentialStatus.NotConfigured) {
                                        SettingAction(
                                            stringResource(R.string.action_remove),
                                            "",
                                            { pendingModelRemoval = profile },
                                        )
                                    }
                                }
                                SettingRow(stringResource(R.string.custom_models_add), "") {
                                    textModelEditor = TextModelEditorRequest()
                                }
                            }
                        }
                        SettingsTab.Voice -> {
                            CollapsibleSettingsSection(
                                sectionKey = "stt",
                                title = stringResource(R.string.section_stt),
                                summary = configuredSummary(sttReady),
                                ready = sttReady,
                                state = fold,
                            ) {
                                SettingRow(
                                    "语音识别 STT",
                                    "豆包实时语音 · ${uiState.voiceStt.label}",
                                    ready = sttReady,
                                ) { editor = Provider.VoiceStt }
                            }
                            CollapsibleSettingsSection(
                                sectionKey = "voice",
                                title = stringResource(R.string.section_voice),
                                summary = configuredSummary(ttsReady),
                                ready = ttsReady,
                                state = fold,
                            ) {
                                SettingRow(
                                    "豆包流式 TTS",
                                    "语音播报与通话 · ${uiState.voiceTts.label}",
                                    ready = ttsReady,
                                ) { editor = Provider.VoiceTts }
                                val currentSpeaker = VoicePreferences.Speakers.firstOrNull {
                                    it.id == uiState.voicePrefs.speakerId
                                } ?: VoicePreferences.Speakers.first()
                                SettingRow("播报音色", "${currentSpeaker.label} · 点击切换") {
                                    val list = VoicePreferences.Speakers
                                    val next = list[(list.indexOf(currentSpeaker) + 1) % list.size]
                                    onSelectSpeaker(next.id)
                                }
                                SettingRow(
                                    "连续语音通话",
                                    if (uiState.voicePrefs.continuousCall) "已开启 · 播报完自动继续聆听" else "已关闭 · 单轮语音",
                                ) { onToggleContinuousCall(!uiState.voicePrefs.continuousCall) }
                                SettingRow(
                                    "自动语音播报",
                                    if (uiState.voicePrefs.autoSpeak) "已开启 · AI 对话与通话自动朗读回复" else "已关闭",
                                ) { onToggleAutoSpeak(!uiState.voicePrefs.autoSpeak) }
                                SettingRow(
                                    "语音打断",
                                    if (uiState.voicePrefs.allowInterrupt) "已开启 · 播报中可随时打断" else "已关闭",
                                ) { onToggleAllowInterrupt(!uiState.voicePrefs.allowInterrupt) }
                                SettingRow(
                                    stringResource(R.string.voice_listen_idle_timeout_title),
                                    stringResource(
                                        R.string.voice_listen_idle_timeout_summary,
                                        uiState.voicePrefs.listenIdleTimeoutSeconds,
                                    ),
                                ) { onCycleListenIdleTimeout() }
                                uiState.voiceTestHint?.let { SettingText(it, 13, 18, color = palette.secondaryText) }
                                SettingAction(
                                    "测试豆包播报",
                                    "请先保存豆包流式 TTS 凭据",
                                    onTestVoicePlayback.takeIf { ttsReady },
                                )
                            }
                        }
                        SettingsTab.Permissions -> {
                            val permRows = permSnapshot.let { AppPermissionStatus.allRows(skillContext) }
                            val permReady = permRows.all { it.granted }
                            CollapsibleSettingsSection(
                                sectionKey = "permissions",
                                title = stringResource(R.string.section_permissions),
                                summary = configuredSummary(permReady),
                                ready = permReady,
                                state = fold,
                            ) {
                                for (row in permRows) {
                                    val label = when (row.kind) {
                                        AppPermissionKind.DefaultAssistant -> stringResource(R.string.perm_default_assistant)
                                        AppPermissionKind.Microphone -> stringResource(R.string.perm_microphone)
                                        AppPermissionKind.Overlay -> stringResource(R.string.perm_overlay)
                                        AppPermissionKind.Notifications -> stringResource(R.string.perm_notifications)
                                        AppPermissionKind.InstallPackages -> stringResource(R.string.perm_install)
                                        AppPermissionKind.Bluetooth -> stringResource(R.string.perm_bluetooth)
                                        AppPermissionKind.NearbyWifi -> stringResource(R.string.perm_nearby_wifi)
                                        AppPermissionKind.FineLocation -> stringResource(R.string.perm_fine_location)
                                        AppPermissionKind.BackgroundLocation -> stringResource(R.string.perm_background_location)
                                        AppPermissionKind.ExactAlarm -> stringResource(R.string.perm_exact_alarm)
                                        AppPermissionKind.BatteryOptimization -> stringResource(R.string.perm_battery_opt)
                                        AppPermissionKind.AutostartGuide -> stringResource(R.string.perm_autostart)
                                    }
                                    SettingRow(
                                        label,
                                        if (row.granted) stringResource(R.string.perm_granted)
                                        else stringResource(R.string.perm_denied),
                                        ready = row.granted,
                                    ) { onPermissionAction(row.kind) }
                                }
                            }
                            CollapsibleSettingsSection(
                                sectionKey = "digital_assistant",
                                title = stringResource(R.string.section_digital_assistant),
                                summary = stringResource(R.string.section_digital_assistant_summary),
                                ready = true,
                                state = fold,
                            ) {
                                SettingRow("设为手机默认数字助手", "长按电源键或手势唤醒 Aqara 智慧助手（点击前往系统设置）") {
                                    try {
                                        val intent = Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        skillContext.startActivity(intent)
                                    } catch (_: Exception) {
                                        try {
                                            skillContext.startActivity(Intent(Settings.ACTION_SETTINGS).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            })
                                        } catch (_: Exception) {}
                                    }
                                }
                            }
                        }

                        SettingsTab.HomeMcp -> {
                            com.aqaraassistant.app.custommcp.CustomMcpSettingsBlock(
                                uiState = uiState,
                                fold = fold,
                                onEditServer = { profile ->
                                    customMcpEditor = profile
                                    customMcpEditorOpen = true
                                },
                                onTestServer = onTestCustomMcpServer,
                                onToggleServer = onToggleCustomMcpServer,
                                onToggleTool = onToggleCustomMcpTool,
                                onAddExaPreset = onAddCustomMcpExaPreset,
                            )
                            CollapsibleSettingsSection(
                                sectionKey = "home_mcp",
                                title = stringResource(R.string.section_home_mcp),
                                summary = configuredSummary(mcpReady),
                                ready = mcpReady,
                                state = fold,
                            ) {
                                val openAqara = { editor = Provider.Aqara }
                                SettingRow(
                                    "Aqara MCP",
                                    uiState.aqara.label,
                                    ready = mcpReady,
                                    onClick = openAqara.takeUnless { uiState.aqaraBusy },
                                )
                                uiState.aqaraConnectionHint?.let { SettingText(it, 13, 18, color = palette.secondaryText) }
                                SettingAction(
                                    "测试连接",
                                    if (uiState.aqaraBusy) "正在处理…" else "请先保存 Aqara 凭据",
                                    onTestAqara.takeIf { !uiState.aqaraBusy && uiState.aqara in UsableStatuses },
                                )
                                val nameCounts = uiState.aqaraHomeChoices.groupingBy { it.name }.eachCount()
                                for (home in uiState.aqaraHomeChoices) {
                                    if (nameCounts[home.name] == 1) {
                                        SettingRow(home.name, "选择此家庭") { pendingHome = home }
                                    } else {
                                        SettingRow(home.name, "家庭重名，请先在 Aqara Home 区分名称")
                                    }
                                }
                                if (uiState.hiddenDevices.isNotEmpty()) {
                                    Spacer(Modifier.height(8.dp))
                                    SettingText("已隐藏的设备块（点击恢复显示）", 13, 18, color = palette.secondaryText)
                                    for (hidden in uiState.hiddenDevices) {
                                        SettingRow(hidden.displayName, "已隐藏 · 点击恢复到首页") {
                                            onUnhideDevice(hidden.stableId)
                                        }
                                    }
                                }
                            }
                        }

                        SettingsTab.Proactive -> {
                            CollapsibleSettingsSection(
                                sectionKey = "proactive",
                                title = stringResource(R.string.section_proactive),
                                summary = if (uiState.proactivePrefs.enabled) {
                                    stringResource(R.string.proactive_settings_enabled_summary)
                                } else {
                                    stringResource(R.string.proactive_settings_disabled_summary)
                                },
                                ready = uiState.proactivePrefs.enabled,
                                state = fold,
                            ) {
                                SettingRow(
                                    stringResource(R.string.proactive_settings_toggle),
                                    if (uiState.proactivePrefs.enabled) {
                                        stringResource(R.string.settings_status_configured)
                                    } else {
                                        stringResource(R.string.settings_status_not_configured)
                                    },
                                ) { onToggleProactiveIntelligence(!uiState.proactivePrefs.enabled) }
                                SettingText(
                                    stringResource(
                                        R.string.proactive_settings_limits_summary,
                                        uiState.proactivePrefs.dailyPushLimit,
                                        uiState.proactivePrefs.dndStartHour,
                                        uiState.proactivePrefs.dndEndHour,
                                    ),
                                    12,
                                    18,
                                    color = palette.secondaryText,
                                )
                                SettingAction(
                                    stringResource(R.string.proactive_settings_clear_history),
                                    stringResource(R.string.proactive_settings_clear_history_hint),
                                ) { onClearProactiveHistory() }
                            }
                            CollapsibleSettingsSection(
                                sectionKey = "memory_graph",
                                title = stringResource(R.string.section_memory_graph, uiState.memoryTriples.size),
                                summary = stringResource(R.string.hub_section_memory_summary, uiState.memoryTriples.size),
                                ready = uiState.memoryTriples.isNotEmpty(),
                                state = fold,
                            ) {
                                MemoryGraphSection(
                                    triples = uiState.memoryTriples,
                                    onAddTriple = onAddMemoryTriple,
                                    onUpdateTriple = onUpdateMemoryTriple,
                                    onDeleteTriple = onDeleteMemoryTriple,
                                    onClearAll = onClearMemoryGraph,
                                )
                            }
                        }
                        SettingsTab.Preferences -> {
                            CollapsibleSettingsSection(
                                sectionKey = "theme",
                                title = stringResource(R.string.section_theme),
                                summary = uiState.voicePrefs.themeMode.label,
                                ready = true,
                                state = fold,
                            ) {
                                SettingRow("磨砂玻璃主题", "${uiState.voicePrefs.themeMode.label} · 点击切换") {
                                    val modes = ThemePreference.entries
                                    val next = modes[(modes.indexOf(uiState.voicePrefs.themeMode) + 1) % modes.size]
                                    onSelectThemeMode(next)
                                }
                                val langLabel = when (uiState.appLanguage) {
                                    AppLanguagePreference.System -> stringResource(R.string.locale_system)
                                    AppLanguagePreference.Chinese -> stringResource(R.string.locale_chinese)
                                    AppLanguagePreference.English -> stringResource(R.string.locale_english)
                                }
                                SettingRow(stringResource(R.string.locale_title), langLabel) {
                                    val modes = AppLanguagePreference.entries
                                    val next = modes[(modes.indexOf(uiState.appLanguage) + 1) % modes.size]
                                    onSelectAppLanguage(next)
                                }
                            }
                        }
                        SettingsTab.History -> {
                            CollapsibleSettingsSection(
                                sectionKey = "execution_history",
                                title = stringResource(R.string.section_execution_history),
                                summary = stringResource(R.string.section_execution_history_summary),
                                ready = uiState.manualExecutionEntries.isNotEmpty(),
                                state = fold,
                            ) {
                                if (uiState.manualExecutionEntries.isEmpty()) {
                                    SettingRow("暂无执行记录", "设备操作反馈会显示在这里（仅本次会话）。")
                                } else {
                                    for (entry in uiState.manualExecutionEntries.take(8)) {
                                        val time = ExecutionTime.format(entry.completedAt.atZone(ZoneId.systemDefault()))
                                        val outcome = when (entry.status) {
                                            LocalExecutionStatus.VERIFIED -> "确认成功"
                                            LocalExecutionStatus.NOT_SENT -> "未发送"
                                            LocalExecutionStatus.UNVERIFIED -> "结果未核实"
                                        }
                                        SettingRow("设备操作 · $outcome", time)
                                    }
                                }
                            }
                        }
                        SettingsTab.Skills -> {
                            CollapsibleSettingsSection(
                                sectionKey = "local_skills",
                                title = stringResource(R.string.section_local_skills),
                                summary = stringResource(R.string.section_local_skills_summary),
                                ready = skills.entries.isNotEmpty(),
                                state = fold,
                            ) {
                                LocalSkillsContent(
                                    catalog = skills,
                                    importing = skillImporting,
                                    notice = skillNotice,
                                    inspectionStatus = skillInspectionStatus,
                                    onChooseFile = {
                                        if (!skillImporting) {
                                            skillInspectionStatus = null
                                            skillPicker.launch(SkillDocumentMimeTypes.copyOf())
                                        }
                                    },
                                    onInspect = { skillInspectionConfirm = true },
                                )
                            }
                        }
                        SettingsTab.About -> {
                            CollapsibleSettingsSection(
                                sectionKey = "about",
                                title = stringResource(R.string.section_about),
                                summary = uiState.versionName.ifBlank { configuredSummary(true) },
                                ready = !com.aqaraassistant.app.update.UpdateAvailability.shouldShowAboutBadge(
                                    uiState.pendingUpdate,
                                    uiState.versionCode,
                                ),
                                state = fold,
                            ) {
                                SettingRow(
                                    stringResource(R.string.about_contact),
                                    stringResource(R.string.about_contact_wechat_line, com.aqaraassistant.app.AuthorContact.WECHAT_DISPLAY_NAME),
                                    onClick = { showWeChatQr = true },
                                )
                                SettingRow(
                                    stringResource(R.string.about_version),
                                    stringResource(
                                        R.string.about_version_fmt,
                                        uiState.versionName,
                                        uiState.versionCode,
                                    ),
                                )
                                uiState.pendingUpdate?.takeIf {
                                    com.aqaraassistant.app.update.UpdateAvailability.hasNewerVersion(
                                        it,
                                        uiState.versionCode,
                                    )
                                }?.let { manifest ->
                                    SettingRow(
                                        stringResource(R.string.update_settings_discovered, manifest.version),
                                        "",
                                        onClick = onInstallPendingUpdate,
                                    )
                                    SettingRow(
                                        stringResource(R.string.update_install_now),
                                        "",
                                        onClick = onInstallPendingUpdate,
                                    )
                                }
                                SettingRow(stringResource(R.string.about_check_update), uiState.updateMessage.orEmpty()) {
                                    onCheckForUpdate()
                                }
                                SettingRow(
                                    stringResource(R.string.about_auto_update),
                                    if (uiState.autoUpdateEnabled) stringResource(R.string.settings_status_configured)
                                    else stringResource(R.string.settings_status_not_configured),
                                ) { onToggleAutoUpdate(!uiState.autoUpdateEnabled) }
                                SettingRow(stringResource(R.string.about_manifest_url), uiState.updateManifestUrl) {
                                    onSetUpdateManifestUrl(uiState.updateManifestUrl)
                                }
                            }
                        }
                    }
                }
            }

            SettingsNavigation(
                modifier = Modifier.align(Alignment.CenterHorizontally),
                onSelect = {
                    if (it == V3Destination.Profile) selectedTab = SettingsTab.Overview
                    else onSelectDestination(it)
                },
            )
        }
    }

    if (selectedTab == SettingsTab.Skills && skillInspectionConfirm) {
        AlertDialog(
            onDismissRequest = { skillInspectionConfirm = false },
            title = { Text("检查本机目录？") },
            text = { Text("只统计本次会话里的目录条数。不执行导入的技能，不联网或访问设备。") },
            confirmButton = {
                TextButton(onClick = {
                    skillInspectionConfirm = false
                    val current = skills
                    skillScope.launch {
                        val count = LocalSkillInspection.countEntries(current, confirmed = true)
                        skillInspectionStatus = if (count != null) "本机只读检查完成：${count} 条" else "未完成本机目录检查"
                    }
                }) { Text("确认检查") }
            },
            dismissButton = { TextButton(onClick = { skillInspectionConfirm = false }) { Text("取消") } },
        )
    }

    selectedHome?.let { home ->
        AlertDialog(
            onDismissRequest = { pendingHome = null },
            title = { Text("选择「${home.name}」？") },
            text = { Text("此选择会在 Aqara 服务中保留，并可能影响该账号的其他 MCP 客户端。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingHome = null
                    onChooseAqaraHome(home)
                }) { Text("确认选择") }
            },
            dismissButton = { TextButton(onClick = { pendingHome = null }) { Text("取消") } },
        )
    }

    AuthorWeChatQrDialog(visible = showWeChatQr, onDismiss = { showWeChatQr = false })

    pendingModelRemoval?.let { profile ->
        val close = { pendingModelRemoval = null }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.editor_remove_model_title, profile.name)) },
            confirmButton = {
                TextButton(onClick = {
                    close()
                    onRemoveTextModelProfile(profile.id)
                }) { Text(stringResource(R.string.editor_remove)) }
            },
            dismissButton = {
                TextButton(onClick = close) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
    TextModelProfileEditorDialog(
        request = textModelEditor,
        onDismiss = { textModelEditor = null },
        hasSavedKey = uiState.textModelStatusById[textModelEditor?.existing?.id] in UsableStatuses,
        onSave = onSaveTextModelProfile,
    )

    if (customMcpEditorOpen) {
        com.aqaraassistant.app.custommcp.CustomMcpEditorDialog(
            initial = customMcpEditor,
            onDismiss = {
                customMcpEditorOpen = false
                customMcpEditor = null
            },
            onSave = onSaveCustomMcpServer,
            onRemove = customMcpEditor?.id?.let { id ->
                {
                    customMcpEditorOpen = false
                    customMcpEditor = null
                    onRemoveCustomMcpServer(id)
                }
            },
        )
    }

    val provider = editor
    if (provider != null) {
        CredentialEditor(
            provider = provider,
            status = when (provider) {
                Provider.Aqara -> uiState.aqara
                Provider.VoiceStt -> uiState.voiceStt
                Provider.VoiceTts -> uiState.voiceTts
            },
            onDismiss = { editor = null },
            onSave = { secret, done ->
                when (provider) {
                    Provider.Aqara -> onSaveAqara(secret, done)
                    Provider.VoiceStt -> {
                        onSaveVoiceStt(secret)
                        done(true)
                    }
                    Provider.VoiceTts -> {
                        onSaveVoiceTts(secret)
                        done(true)
                    }
                }
            },
            onRemove = {
                editor = null
                when (provider) {
                    Provider.Aqara -> onRemoveAqara()
                    Provider.VoiceStt -> onRemoveVoiceStt()
                    Provider.VoiceTts -> onRemoveVoiceTts()
                }
            },
        )
    }

}

@Composable
private fun SettingsOverviewRow(title: String, summary: String, onClick: () -> Unit) {
    val palette = LocalV3Glass.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 58.dp).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            SettingText(title, 15, 21)
            if (summary.isNotBlank()) {
                Text(summary, color = palette.secondaryText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        SettingText("›", 20, 28)
    }
}

private val SkillDocumentMimeTypes = arrayOf("text/markdown", "text/x-markdown", "text/plain")

private fun readSkillDocument(context: Context, uri: Uri, existing: LocalSkillCatalog): LocalSkillImportResult {
    if (uri.scheme != "content") return LocalSkillImportResult.Invalid
    return try {
        val resolver = context.contentResolver
        if (resolver.getType(uri) !in SkillDocumentMimeTypes) return LocalSkillImportResult.Invalid
        resolver.openInputStream(uri)?.use(existing::importMarkdown) ?: LocalSkillImportResult.Invalid
    } catch (_: IOException) {
        LocalSkillImportResult.Invalid
    } catch (_: SecurityException) {
        LocalSkillImportResult.Invalid
    } catch (_: IllegalArgumentException) {
        LocalSkillImportResult.Invalid
    }
}

@Composable
private fun LocalSkillsContent(
    catalog: LocalSkillCatalog,
    importing: Boolean,
    notice: String?,
    inspectionStatus: String?,
    onChooseFile: () -> Unit,
    onInspect: () -> Unit,
) {
    SettingRow("选择 SKILL.md", "仅显示名称和版本，不执行或发送给模型", onClick = onChooseFile.takeUnless { importing })
    if (importing) SettingText("正在读取文档…", 13, 20)
    if (notice != null) SettingText(notice, 13, 20)
    SettingRow("检查本机技能目录", "仅统计条数 · 需要确认", onClick = onInspect.takeUnless { importing })
    if (inspectionStatus != null) SettingText(inspectionStatus, 13, 20)
    if (catalog.entries.isEmpty()) {
        SettingRow("暂无已导入技能", "仅本次设置会话保留目录。")
    } else {
        for (entry in catalog.entries) {
            val version = entry.version?.let { "版本 $it" } ?: "未声明版本"
            SettingRow(entry.id, "$version · 不可执行")
        }
    }
}

@Composable
internal fun SettingRow(
    title: String,
    subtitle: String,
    ready: Boolean? = null,
    onClick: (() -> Unit)? = null,
) {
    val palette = LocalV3Glass.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).settingsGlass(18.dp)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(start = 16.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingText(title, 15, 21)
                if (ready != null) {
                    Box(
                        Modifier.clip(RoundedCornerShape(9.dp))
                            .background(if (ready) Color(0x3322C55E) else Color(0x33EF4444))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(
                            if (ready) "已配置成功" else "待配置",
                            color = if (ready) Color(0xFF22C55E) else Color(0xFFEF4444),
                            fontSize = 11.sp,
                        )
                    }
                }
            }
            if (subtitle.isNotBlank()) SettingText(subtitle, 12, 17, color = palette.secondaryText)
        }
        if (onClick != null) SettingText("›", 20, 28)
    }
}

@Composable
internal fun SettingAction(label: String, unavailable: String, onClick: (() -> Unit)? = null) {
    val palette = LocalV3Glass.current
    Column(
        Modifier.fillMaxWidth().heightIn(min = 50.dp).settingsGlass(24.dp)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        SettingText(label, 15, 21, color = if (onClick != null) palette.onGlass else palette.secondaryText)
        if (onClick == null) SettingText(unavailable, 12, 17, color = palette.secondaryText)
    }
}

@Composable
private fun SettingsNavigation(modifier: Modifier, onSelect: (V3Destination) -> Unit) {
    Row(
        modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            .fillMaxWidth().heightIn(min = 56.dp)
            .settingsGlass(28.dp).selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(
            V3Destination.Home to stringResource(R.string.nav_home),
            V3Destination.Assistant to stringResource(R.string.nav_ai),
            V3Destination.Profile to stringResource(R.string.nav_profile),
        )
            .forEach { (tab, label) ->
                Box(
                    Modifier.weight(1f).heightIn(min = 56.dp)
                        .selectable(tab == V3Destination.Profile, role = Role.Tab, onClick = { onSelect(tab) }),
                    contentAlignment = Alignment.Center,
                ) {
                    SettingText(label, if (tab == V3Destination.Assistant) 19 else 17, 26)
                }
            }
    }
}

@Composable
private fun CredentialEditor(
    provider: Provider,
    status: V3CredentialStatus,
    onDismiss: () -> Unit,
    onSave: (String, (Boolean) -> Unit) -> Unit,
    onRemove: () -> Unit,
) {
    var secret by remember(provider) { mutableStateOf("") }
    var confirmingRemove by remember(provider) { mutableStateOf(false) }
    val needsEndpoint = provider == Provider.Aqara
    val protection = rememberEditorProtection()
    val close = { onDismiss() }
    val exit = { protection.requestExit(needsEndpoint && secret.isNotEmpty(), close) }
    ClearEditorSecretOnBackground {
        if (needsEndpoint) {
            secret = AqaraCredentialPaste.officialUrlInDraft(secret).orEmpty()
            confirmingRemove = false
        } else close()
    }
    if (confirmingRemove) {
        AlertDialog(
            onDismissRequest = { confirmingRemove = false },
            title = { Text("移除 ${provider.label} 凭据？") },
            text = { Text("此操作只清除本机保存的配置，不会在服务商处吊销密钥。") },
            confirmButton = { TextButton(onClick = onRemove) { Text("移除") } },
            dismissButton = { TextButton(onClick = { confirmingRemove = false }) { Text("取消") } },
        )
    } else {
        val clipboard = LocalClipboardManager.current
        val aqara = remember(needsEndpoint, secret) { if (needsEndpoint) AqaraCredentialPaste.parse(secret) else null }
        AlertDialog(
            onDismissRequest = exit,
            properties = androidx.compose.ui.window.DialogProperties(dismissOnClickOutside = !needsEndpoint),
            title = { Text("配置 ${provider.label}") },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(if (needsEndpoint) "粘贴 Aqara Agent 的整段 MCP 配置，或把服务地址和密钥一起粘贴。" else "仅保存到本机，不会自动连接。替换配置时需重新填写。")
                    OutlinedTextField(
                        value = secret,
                        enabled = !protection.saving,
                        onValueChange = { secret = it },
                        label = { Text(if (needsEndpoint) "MCP 凭据" else "API Key") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = !needsEndpoint,
                        maxLines = if (needsEndpoint) 4 else 1,
                        supportingText = {
                            if (needsEndpoint && secret.isNotBlank()) {
                                Text(if (aqara != null) "已识别服务地址和密钥" else "请粘贴官方 MCP 地址及有效密钥")
                            }
                        },
                        visualTransformation = if (needsEndpoint && AqaraCredentialPaste.officialUrlInDraft(secret) == secret) {
                            VisualTransformation.None
                        } else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                    if (needsEndpoint) {
                        TextButton(enabled = !protection.saving, onClick = { clipboard.getText()?.text?.let { secret = it } }) { Text("粘贴凭据") }
                    }
                    if (protection.saveFailed) Text(stringResource(R.string.editor_save_failed))
                    if (status != V3CredentialStatus.NotConfigured) {
                        TextButton(enabled = !protection.saving, onClick = { confirmingRemove = true }) { Text("移除本机凭据") }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !protection.saving && (if (needsEndpoint) aqara != null else secret.isNotBlank()),
                    onClick = {
                        val value = aqara?.token ?: secret.trim()
                        protection.save(close) { done -> onSave(value, done) }
                    },
                ) { Text(stringResource(if (protection.saving) R.string.editor_saving else R.string.action_save_local)) }
            },
            dismissButton = {
                TextButton(enabled = !protection.saving, onClick = exit) { Text(stringResource(R.string.action_cancel)) }
            },
        )
        ConfirmSettingsDraftDiscard(protection, close)
    }
}

@Composable
internal fun SettingText(
    value: String,
    size: Int,
    lineHeight: Int,
    color: Color = LocalV3Glass.current.onGlass,
) {
    Text(value, color = color, fontSize = size.sp, lineHeight = lineHeight.sp, letterSpacing = 0.sp)
}
