package com.aqaraassistant.app.settings

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.activity.ComponentActivity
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import android.content.Intent
import android.provider.Settings
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import com.aqaraassistant.app.R
import com.aqaraassistant.app.model.ModelRunModePolicy
import com.aqaraassistant.app.security.AqaraCredentialPaste
import com.aqaraassistant.app.model.TextModelBuiltinProfiles
import com.aqaraassistant.app.model.TextModelProfile
import com.aqaraassistant.app.model.TextModelProtocol
import com.aqaraassistant.app.permissions.AppPermissionKind
import com.aqaraassistant.app.permissions.AppPermissionStatus
import com.aqaraassistant.app.storage.AppLanguagePreference
import com.aqaraassistant.app.storage.HiddenDeviceRecord
import com.aqaraassistant.app.storage.MemoryGraphTriple
import com.aqaraassistant.app.storage.ModelRunMode
import com.aqaraassistant.app.storage.ThemePreference
import com.aqaraassistant.app.storage.VoiceCallProvider
import com.aqaraassistant.app.storage.VoicePreferences
import com.aqaraassistant.app.storage.VoiceSttProvider
import com.aqaraassistant.app.storage.VoiceTtsProvider
import com.aqaraassistant.localllm.LocalModelInstallState
import com.aqaraassistant.localllm.LocalModelsSnapshot
import android.provider.OpenableColumns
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
    val voiceModelBest: V3CredentialStatus = V3CredentialStatus.NotConfigured,
    val voicePrefs: VoicePreferences = VoicePreferences(),
    val modelBestRealtimeModels: List<String> = emptyList(),
    val modelBestModelsHint: String? = null,
    val modelBestModelsBusy: Boolean = false,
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
    val customMcpSecretConfigured: Set<String> = emptySet(),
    val pendingUpdate: com.aqaraassistant.app.update.AppUpdateManifest? = null,
    val modelRunMode: ModelRunMode = ModelRunMode.CLOUD,
    val hybridAllowCloudFallback: Boolean = false,
    val localModelUseMirror: Boolean = true,
    val localPartialGpu: Boolean = false,
    val localModelUseGpu: Boolean = false,
    val localModelsSnapshot: LocalModelsSnapshot = LocalModelsSnapshot(),
)

private enum class SettingsTab(val label: String, val semanticsLabel: String) {
    Models("模型配置", "AI 模型与 API"),
    HomeMcp("家庭 MCP", "家庭连接 · MCP"),
    Other("其他设置", "执行记录"),
}

private enum class Provider(val label: String) {
    Aqara("Aqara MCP"),
    VoiceStt("豆包实时语音识别"),
    VoiceTts("豆包流式语音合成"),
    ModelBestVoice("面壁 ModelBest 语音 API Key"),
}

private val ExecutionTime = DateTimeFormatter.ofPattern("HH:mm")

/** Survives a settings recomposition that drops the remembered editor flag. */
internal object McpEditorGate {
    val open = androidx.compose.runtime.mutableStateOf(false)
}
private val UsableStatuses = setOf(V3CredentialStatus.SavedLocally, V3CredentialStatus.Verified)

/**
 * Full-screen adaptive Settings surface with Day/Night frosted glass theme:
 * - Top readiness indicator card (green dot when all ready, red dot listing missing configs)
 * - 3 tabs:
 *   1) 模型配置: 1. 工作模型  2. 语音识别模型  3. 语音实时交互模型
 *   2) 家庭 MCP: Aqara MCP credentials, connection test, home picker, hidden device recovery
 *   3) 其他设置: Day/Night frosted glass theme, permissions, execution history, local skills
 */
@Composable
fun V3SettingsScreen(
    uiState: V3SettingsUiState,
    onSelectDestination: (V3Destination) -> Unit,
    onSaveAqara: (bearerToken: String) -> Unit,
    onRemoveAqara: () -> Unit,
    onSaveTextModelProfile: (TextModelProfile, apiKey: String) -> Unit,
    onRemoveTextModelProfile: (String) -> Unit,
    onClearTextModelApiKey: (String) -> Unit = {},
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
    onSaveVoiceModelBest: (String) -> Unit = {},
    onRemoveVoiceModelBest: () -> Unit = {},
    onCycleVoiceSttProvider: () -> Unit = {},
    onCycleVoiceTtsProvider: () -> Unit = {},
    onCycleVoiceCallProvider: () -> Unit = {},
    onCycleModelBestTtsStyle: () -> Unit = {},
    onRefreshModelBestModels: () -> Unit = {},
    onSaveModelBestRealtimeModelId: (String) -> Unit = {},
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
    onSaveCustomMcpServer: (com.aqaraassistant.app.custommcp.CustomMcpServerProfile, String?, Boolean) -> Unit =
        { _, _, _ -> },
    onRemoveCustomMcpServer: (String) -> Unit = {},
    onTestCustomMcpServer: (String) -> Unit = {},
    onToggleCustomMcpServer: (String, Boolean) -> Unit = { _, _ -> },
    onToggleCustomMcpTool: (String, String, Boolean) -> Unit = { _, _, _ -> },
    onAddCustomMcpExaPreset: () -> Unit = {},
    onSetModelRunMode: (ModelRunMode) -> Unit = {},
    onToggleHybridCloudFallback: (Boolean) -> Unit = {},
    onToggleLocalModelMirror: (Boolean) -> Unit = {},
    onPartialGpu: (Boolean) -> Unit = {},
    onTuneLocalCpu: () -> Unit = {},
    onToggleLocalModelUseGpu: (Boolean) -> Unit = {},
    onDownloadLocalModel: (String) -> Unit = {},
    onCancelLocalModelDownload: (String) -> Unit = {},
    onLoadLocalModel: (String) -> Unit = {},
    onUnloadLocalModel: () -> Unit = {},
    onDeleteLocalModel: (String) -> Unit = {},
    onImportLocalModel: (Uri, String) -> Unit = { _, _ -> },
) {
    val palette = LocalV3Glass.current
    var selectedTab by remember(initialOpenHomeConnection) {
        mutableStateOf(if (initialOpenHomeConnection) SettingsTab.HomeMcp else SettingsTab.Models)
    }
    var tabBackConsumed by remember { mutableStateOf(false) }
    var pendingHome by remember { mutableStateOf<AqaraCatalogHome?>(null) }
    var editor by remember { mutableStateOf<Provider?>(null) }
    var modelBestModelDialogOpen by remember { mutableStateOf(false) }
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
    val localGgufPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val fileName = runCatching {
                skillContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }.getOrNull() ?: "local-minicpm.gguf"
            onImportLocalModel(uri, fileName)
        }
    }
    val onBack: () -> Unit = {
        editor = null
        skillInspectionConfirm = false
        if (selectedTab != SettingsTab.Models || tabBackConsumed) {
            selectedTab = SettingsTab.Models
            tabBackConsumed = false
        } else {
            onSelectDestination(V3Destination.Home)
        }
    }
    BackHandler(enabled = editor == null && pendingHome == null && !skillInspectionConfirm, onBack = onBack)
    val scroll = androidx.compose.runtime.key(selectedTab) { rememberScrollState() }

    // Readiness calculation (supports ON_DEVICE / CLOUD / HYBRID)
    val localSnap = uiState.localModelsSnapshot
    val localLoaded = localSnap.activeLoadedModelId != null
    val activeCloudStatus = com.aqaraassistant.app.readiness.AppSessionReadiness.activeTextStatus(
        uiState.activeTextModelId,
        uiState.textModelStatusById,
    )
    val hasActiveCloudProfile = uiState.activeTextModelId != null &&
        uiState.textModelProfiles.any { it.id == uiState.activeTextModelId }
    val workModelReady = ModelRunModePolicy.isTextModelReadyForMode(
        mode = uiState.modelRunMode,
        localModelLoaded = localLoaded,
        activeCloudStatus = activeCloudStatus,
        hasActiveCloudProfile = hasActiveCloudProfile,
        hybridAllowCloudFallback = uiState.hybridAllowCloudFallback,
    )
    val realtimeCallSelected = uiState.voicePrefs.callProvider != VoiceCallProvider.PIPELINE
    val sttReady = when (uiState.voicePrefs.sttProvider) {
        VoiceSttProvider.DOUBAO -> uiState.voiceStt in UsableStatuses
        VoiceSttProvider.MODELBEST -> false
        VoiceSttProvider.ON_DEVICE -> true
    }
    val ttsReady = if (realtimeCallSelected || uiState.voicePrefs.ttsProvider == VoiceTtsProvider.MODELBEST) {
        uiState.voiceModelBest in UsableStatuses
    } else {
        uiState.voiceTts in UsableStatuses
    }
    val mcpReady = uiState.aqara == V3CredentialStatus.Verified
    val missingItems = buildList {
        if (!workModelReady) add(stringResource(R.string.settings_missing_work_model))
        if (!sttReady) add(stringResource(R.string.settings_missing_stt))
        if (!ttsReady) add(stringResource(R.string.settings_missing_tts))
        if (!mcpReady) add(stringResource(R.string.settings_missing_mcp))
    }
    val fold = rememberCollapsibleSectionState()
    var textModelEditor by remember { mutableStateOf<TextModelEditorRequest?>(null) }
    var showWeChatQr by remember { mutableStateOf(false) }
    var customMcpEditorOpen by remember { mutableStateOf(false) }
    // Module state as well as remember: the add-row click was setting the
    // remembered flag and the editor composable still never ran.
    val mcpEditorGate = McpEditorGate.open
    var customMcpEditor by remember {
        mutableStateOf<com.aqaraassistant.app.custommcp.CustomMcpServerProfile?>(null)
    }
    androidx.compose.runtime.LaunchedEffect(uiState.customMcpServers, customMcpEditor?.id) {
        val id = customMcpEditor?.id ?: return@LaunchedEffect
        uiState.customMcpServers.firstOrNull { it.id == id }?.let { customMcpEditor = it }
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
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
                    .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 16.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        SettingText(stringResource(R.string.settings_title), 28, 36)
                        SettingText(
                            uiState.homeLabel ?: stringResource(R.string.settings_home_disconnected),
                            13, 18, color = palette.secondaryText,
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))

                // Top Readiness Status Banner (Green dot / Red dot + explicit missing list)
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
                            color = palette.onGlass,
                        )
                        SettingText(
                            if (allReady) stringResource(R.string.settings_ready_detail)
                            else stringResource(R.string.settings_incomplete_missing, missingItems.joinToString("、")),
                            12, 17,
                            color = if (allReady) Color(0xFF16A34A) else Color(0xFFF87171),
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                // 3-Tab Switcher: 模型配置 | 家庭 MCP | 其他设置
                Row(
                    Modifier.fillMaxWidth().settingsGlass(18.dp).padding(4.dp).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SettingsTab.entries.forEach { tab ->
                        val active = tab == selectedTab
                        Box(
                            Modifier.weight(1f).heightIn(min = 42.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (active) palette.chipSelectedFill else Color.Transparent)
                                .semantics(mergeDescendants = true) {
                                    contentDescription = tab.semanticsLabel
                                }
                                .clickable(role = Role.Tab) {
                                    selectedTab = tab
                                    tabBackConsumed = true
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                tab.label,
                                color = if (active) palette.chipSelectedText else palette.onGlass,
                                fontSize = 14.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    when (selectedTab) {
                        SettingsTab.Models -> {
                            CollapsibleSettingsSection(
                                sectionKey = "model_run_mode",
                                title = "推理运行模式",
                                summary = uiState.modelRunMode.shortTag,
                                ready = workModelReady,
                                state = fold,
                            ) {
                                for (mode in ModelRunMode.entries) {
                                    val selected = uiState.modelRunMode == mode
                                    val desc = when (mode) {
                                        ModelRunMode.ON_DEVICE -> "仅使用 MiniCPM 本地推理，严禁隐式回退云端（保留 MCP 设备网络控制）"
                                        ModelRunMode.CLOUD -> "使用下方已配置的云端大模型 API"
                                        ModelRunMode.HYBRID -> "优先使用 MiniCPM 本地推理；仅在已授权时允许回退云端"
                                    }
                                    SettingRow(
                                        (if (selected) "✓ " else "") + mode.label,
                                        desc,
                                        ready = selected,
                                    ) { onSetModelRunMode(mode) }
                                }
                                if (uiState.modelRunMode == ModelRunMode.HYBRID) {
                                    SettingRow(
                                        "允许混合模式回退云端",
                                        if (uiState.hybridAllowCloudFallback) "已授权 · 本地未加载时显式使用云端" else "已拒绝 · 本地不可用时不访问云端模型",
                                        ready = uiState.hybridAllowCloudFallback,
                                    ) { onToggleHybridCloudFallback(!uiState.hybridAllowCloudFallback) }
                                }
                            }
                            CollapsibleSettingsSection(
                                sectionKey = "local_minicpm",
                                title = "MiniCPM 端侧模型（本地 GGUF）",
                                summary = when {
                                    localSnap.entries.any { it.state == LocalModelInstallState.LOADING } -> "正在加载"
                                    localLoaded -> "已加载"
                                    else -> "未加载"
                                },
                                ready = localLoaded,
                                state = fold,
                            ) {
                                SettingText("端侧或混合模式下，打开应用会自动恢复上次加载的模型。手动卸载后停止自动恢复。", 12, 17, color = palette.secondaryText)
                                val res = localSnap.resources
                                SettingRow(
                                    "手机端侧资源",
                                    "可用存储 ${res.availableStorageMb} MB · 可用内存 ${res.availableRamMb} MB / 总 ${res.totalRamMb} MB",
                                )
                                localSnap.statusBanner?.let { banner ->
                                    SettingText(banner, 12, 17, color = palette.secondaryText)
                                }
                                localSnap.activeBackendSummary?.let { backend ->
                                    SettingText("运行后端：$backend", 12, 17, color = Color(0xFF22C55E))
                                }
                                localSnap.lastInferenceStats?.let { st ->
                                    val backendSuffix = st.backendInfo.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                                    SettingText(
                                        "最近端侧推理：${if (st.firstVisibleMs != null) "首字" else "首片"} ${st.firstVisibleMs ?: st.ttftMs}ms · 生成 ${"%.1f".format(st.decodeTokensPerSecond)} tok/s · 总耗时 ${st.totalMs}ms（${st.generatedTokens} tok）$backendSuffix",
                                        12, 17, color = Color(0xFF38BDF8),
                                    )
                                }
                                SettingRow(
                                    "硬件加速引擎",
                                    if (uiState.localModelUseGpu) {
                                        "Vulkan GPU（实验性 · 若无响应请切回纯 CPU）· 点击切回纯 CPU"
                                    } else {
                                        "纯 CPU 极速（骁龙大核 + Arm KleidiAI · 稳定推荐）· 点击试用 Vulkan GPU"
                                    },
                                ) { onToggleLocalModelUseGpu(!uiState.localModelUseGpu) }
                                if (uiState.localModelUseGpu) {
                                    SettingRow(
                                        "Vulkan 卸载层数",
                                        if (uiState.localPartialGpu) "最多 12 层 · 点击切换全部层并重新加载"
                                        else "全部层 · 点击切换最多 12 层并重新加载",
                                    ) { onPartialGpu(!uiState.localPartialGpu) }
                                } else if (localSnap.activeLoadedModelId != null) {
                                    SettingRow("重新测试 CPU 线程数", "空闲时自动测速，点击重新测试。省电或发热时暂停。") { onTuneLocalCpu() }
                                }
                                SettingRow(
                                    "下载通道",
                                    if (uiState.localModelUseMirror) "国内高速镜像（hf-mirror）· 点击切换官方源" else "HuggingFace 官方源 · 点击切换国内镜像",
                                ) { onToggleLocalModelMirror(!uiState.localModelUseMirror) }
                                for (entry in localSnap.entries) {
                                    val sizeMb = entry.totalBytes / (1024L * 1024L)
                                    val subtitle = when (entry.state) {
                                        LocalModelInstallState.NOT_INSTALLED ->
                                            "${entry.spec.quantization} · ${sizeMb}MB · ${entry.spec.license} · ${entry.spec.description}"
                                        LocalModelInstallState.DOWNLOADING ->
                                            "下载中 ${(entry.progress * 100).toInt()}%（${entry.downloadedBytes / (1024L * 1024L)} / ${sizeMb}MB）"
                                        LocalModelInstallState.DOWNLOADED ->
                                            "已就绪（${sizeMb}MB）· ${entry.sha256?.take(12)?.let { "SHA256:$it…" } ?: entry.spec.license}"
                                        LocalModelInstallState.LOADING -> "正在加载进内存…"
                                        LocalModelInstallState.LOADED -> "● 当前运行中（${sizeMb}MB）"
                                        LocalModelInstallState.ERROR -> "错误：${entry.errorMessage ?: "请重试"}"
                                    }
                                    val (badgeText, badgeColor) = when (entry.state) {
                                        LocalModelInstallState.LOADED -> "运行中" to Color(0xFF22C55E)
                                        LocalModelInstallState.DOWNLOADED -> "已下载" to Color(0xFF38BDF8)
                                        LocalModelInstallState.DOWNLOADING, LocalModelInstallState.LOADING -> "处理中" to Color(0xFF38BDF8)
                                        LocalModelInstallState.NOT_INSTALLED -> "未下载" to Color(0xFF94A3B8)
                                        LocalModelInstallState.ERROR -> "异常" to Color(0xFFEF4444)
                                    }
                                    SettingRow(
                                        entry.spec.displayName + if (entry.spec.recommended) " · 推荐" else "",
                                        subtitle,
                                        badgeText = badgeText,
                                        badgeColor = badgeColor,
                                    )
                                    when (entry.state) {
                                        LocalModelInstallState.NOT_INSTALLED, LocalModelInstallState.ERROR -> {
                                            if (!entry.spec.isImported) {
                                                SettingAction("下载模型（${sizeMb}MB）", "", { onDownloadLocalModel(entry.spec.id) })
                                            }
                                            if (entry.state == LocalModelInstallState.ERROR && entry.filePath != null) {
                                                SettingAction("尝试加载", "", { onLoadLocalModel(entry.spec.id) })
                                                SettingAction("删除文件", "", { onDeleteLocalModel(entry.spec.id) })
                                            }
                                        }
                                        LocalModelInstallState.DOWNLOADING -> {
                                            SettingAction("取消下载", "", { onCancelLocalModelDownload(entry.spec.id) })
                                        }
                                        LocalModelInstallState.DOWNLOADED -> {
                                            SettingAction("加载到端侧引擎", "", { onLoadLocalModel(entry.spec.id) })
                                            SettingAction("删除释放空间", "", { onDeleteLocalModel(entry.spec.id) })
                                        }
                                        LocalModelInstallState.LOADED -> {
                                            SettingAction("卸载释放内存", "", { onUnloadLocalModel() })
                                            SettingAction("删除模型文件", "", { onDeleteLocalModel(entry.spec.id) })
                                        }
                                        LocalModelInstallState.LOADING -> Unit
                                    }
                                }
                                SettingRow("从手机本地导入 .gguf 文件", "无需下载直接导入本机已下载的 MiniCPM GGUF 权重") {
                                    localGgufPicker.launch(arrayOf("*/*"))
                                }
                            }
                            CollapsibleSettingsSection(
                                sectionKey = "custom_models",
                                title = stringResource(R.string.section_custom_models),
                                summary = configuredSummary(hasActiveCloudProfile && com.aqaraassistant.app.readiness.AppSessionReadiness.credentialUsable(activeCloudStatus)),
                                ready = hasActiveCloudProfile && com.aqaraassistant.app.readiness.AppSessionReadiness.credentialUsable(activeCloudStatus),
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
                                    val status = uiState.textModelStatusById[profile.id]
                                        ?: V3CredentialStatus.NotConfigured
                                    val ready = status in UsableStatuses
                                    val builtin = TextModelBuiltinProfiles.isBuiltinProfileId(profile.id)
                                    val subtitle = buildString {
                                        append(
                                            when (profile.protocol) {
                                                TextModelProtocol.OPENAI_COMPATIBLE -> stringResource(R.string.protocol_openai)
                                                TextModelProtocol.ANTHROPIC -> stringResource(R.string.protocol_anthropic)
                                                TextModelProtocol.GEMINI_NATIVE -> stringResource(R.string.protocol_gemini)
                                            },
                                        )
                                        append(" · ")
                                        append(
                                            when {
                                                builtin && status == V3CredentialStatus.NotConfigured -> "未填写 API Key"
                                                status == V3CredentialStatus.NotConfigured -> status.label
                                                status == V3CredentialStatus.SavedLocally -> "已配置"
                                                else -> status.label
                                            },
                                        )
                                        if (builtin) append(" · 内置")
                                    }
                                    SettingRow(
                                        profile.name,
                                        subtitle,
                                        ready = ready,
                                        onClick = { textModelEditor = TextModelEditorRequest(profile) },
                                    )
                                    if (uiState.activeTextModelId != profile.id) {
                                        SettingAction(
                                            stringResource(R.string.custom_models_set_active),
                                            "",
                                            { onSetActiveTextModel(profile.id) },
                                        )
                                    }
                                    if (ready) {
                                        SettingAction(
                                            stringResource(R.string.custom_models_test),
                                            "",
                                            { onTestTextModel(profile.id) },
                                        )
                                    }
                                    if (status != V3CredentialStatus.NotConfigured) {
                                        SettingAction(
                                            "清除 API Key",
                                            "",
                                            { onClearTextModelApiKey(profile.id) },
                                        )
                                    }
                                    if (!builtin && ready) {
                                        SettingAction(
                                            stringResource(R.string.action_remove),
                                            "",
                                            { onRemoveTextModelProfile(profile.id) },
                                        )
                                    }
                                }
                                SettingRow(
                                    stringResource(R.string.custom_models_add),
                                    "",
                                    testTag = "settings_add_text_model",
                                ) {
                                    textModelEditor = TextModelEditorRequest()
                                }
                            }
                            CollapsibleSettingsSection(
                                sectionKey = "stt",
                                title = stringResource(R.string.section_stt),
                                summary = configuredSummary(sttReady),
                                ready = sttReady,
                                state = fold,
                            ) {
                                SettingRow(
                                    "识别引擎（按下说话 / 语音栏）",
                                    if (uiState.voicePrefs.sttProvider == VoiceSttProvider.MODELBEST) "旧面壁识别配置 · 点击改选豆包（云端）或手机系统" else "${uiState.voicePrefs.sttProvider.label} · 点击切换（豆包云端 / 手机系统）",
                                    ready = sttReady,
                                ) { onCycleVoiceSttProvider() }
                                if (uiState.voicePrefs.sttProvider == VoiceSttProvider.MODELBEST) {
                                    SettingRow(
                                        "面壁实时通话与识别说明",
                                        "实时通话不保证原文转写；点击选择独立识别引擎，面壁推理和播报不受影响",
                                        ready = false,
                                    ) { onCycleVoiceSttProvider() }
                                }
                                SettingRow(
                                    "豆包实时识别凭据",
                                    "豆包流式 ASR · ${uiState.voiceStt.label}",
                                    ready = uiState.voiceStt in UsableStatuses,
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
                                    "实时语音交互模式",
                                    "${uiState.voicePrefs.callProvider.label} · 点击切换",
                                    ready = !realtimeCallSelected || uiState.voiceModelBest in UsableStatuses,
                                ) { onCycleVoiceCallProvider() }
                                SettingRow(
                                    "语音合成（TTS）引擎",
                                    "${uiState.voicePrefs.ttsProvider.label} · 点击切换",
                                    ready = ttsReady,
                                ) { onCycleVoiceTtsProvider() }
                                SettingRow(
                                    "面壁 ModelBest 语音 Key",
                                    "通用实时通话 / VoxCPM2 语音合成 · ${uiState.voiceModelBest.label}",
                                    ready = uiState.voiceModelBest in UsableStatuses,
                                ) { editor = Provider.ModelBestVoice }
                                val activeModelBestRtId = if (
                                    uiState.voicePrefs.callProvider == VoiceCallProvider.MODELBEST_REALTIME_O5
                                ) {
                                    uiState.voicePrefs.modelBestRealtimeModel
                                } else {
                                    uiState.voicePrefs.modelBestRealtimeO45Model
                                }
                                SettingRow(
                                    "读取面壁可用模型（/v1/models）",
                                    when {
                                        uiState.modelBestModelsBusy -> "正在查询平台模型列表…"
                                        !uiState.modelBestModelsHint.isNullOrBlank() -> uiState.modelBestModelsHint
                                        else -> "点击自动检测账号已开通的实时模型，避免 404"
                                    },
                                    ready = uiState.modelBestRealtimeModels.isNotEmpty(),
                                ) {
                                    if (!uiState.modelBestModelsBusy) onRefreshModelBestModels()
                                }
                                SettingRow(
                                    "面壁实时模型 ID",
                                    "$activeModelBestRtId · 点击点选或手填精确 ID",
                                ) { modelBestModelDialogOpen = true }
                                SettingRow(
                                    "豆包流式 TTS 凭据",
                                    "语音播报与通话 · ${uiState.voiceTts.label}",
                                    ready = uiState.voiceTts in UsableStatuses,
                                ) { editor = Provider.VoiceTts }
                                if (uiState.voicePrefs.ttsProvider == VoiceTtsProvider.MODELBEST) {
                                    val currentStyle = VoicePreferences.ModelBestTtsStyles.firstOrNull {
                                        it.id == uiState.voicePrefs.modelBestTtsStyle
                                    } ?: VoicePreferences.ModelBestTtsStyles.first()
                                    SettingRow("面壁 VoxCPM2 风格", "${currentStyle.label} · 点击切换") {
                                        onCycleModelBestTtsStyle()
                                    }
                                } else {
                                    val currentSpeaker = VoicePreferences.Speakers.firstOrNull {
                                        it.id == uiState.voicePrefs.speakerId
                                    } ?: VoicePreferences.Speakers.first()
                                    SettingRow("豆包播报音色", "${currentSpeaker.label} · 点击切换") {
                                        val list = VoicePreferences.Speakers
                                        val next = list[(list.indexOf(currentSpeaker) + 1) % list.size]
                                        onSelectSpeaker(next.id)
                                    }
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
                                val ttsTestTitle = if (uiState.voicePrefs.ttsProvider == VoiceTtsProvider.MODELBEST) {
                                    "测试面壁 VoxCPM2 播报"
                                } else {
                                    "测试豆包播报"
                                }
                                val ttsTestHint = if (uiState.voicePrefs.ttsProvider == VoiceTtsProvider.MODELBEST) {
                                    "请先保存面壁 ModelBest 语音 API Key"
                                } else {
                                    "请先保存豆包流式 TTS 凭据"
                                }
                                SettingAction(
                                    ttsTestTitle,
                                    ttsTestHint,
                                    onTestVoicePlayback.takeIf { ttsReady },
                                )
                            }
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
                                        AppPermissionKind.ReadCalendar -> stringResource(R.string.perm_read_calendar)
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
                        }

                        SettingsTab.HomeMcp -> {
                            com.aqaraassistant.app.custommcp.CustomMcpSettingsBlock(
                                uiState = uiState,
                                fold = fold,
                                onEditServer = { profile ->
                                    android.util.Log.i("AqaraCi", "custom-mcp-edit null=${profile == null}")
                                    customMcpEditor = profile
                                    customMcpEditorOpen = true
                                    McpEditorGate.open.value = true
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

                        SettingsTab.Other -> {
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
                onSelect = { if (it != V3Destination.Profile) onSelectDestination(it) },
            )
            if (customMcpEditorOpen || mcpEditorGate.value) {
                android.util.Log.i("AqaraCi", "mcp-dialog-branch local=$customMcpEditorOpen gate=${mcpEditorGate.value}")
                val editingId = customMcpEditor?.id
                com.aqaraassistant.app.custommcp.CustomMcpEditorDialog(
                    initial = customMcpEditor,
                    editingHasStoredSecret = editingId != null && editingId in uiState.customMcpSecretConfigured,
                    busy = editingId != null && uiState.customMcpBusyId == editingId,
                    testMessage = editingId?.let { uiState.customMcpMessages[it] },
                    discoveredTools = editingId?.let { uiState.customMcpDiscovered[it] }.orEmpty(),
                    toolEnables = customMcpEditor?.tools.orEmpty(),
                    onToggleDiscoveredTool = { tool, enabled ->
                        editingId?.let { onToggleCustomMcpTool(it, tool, enabled) }
                        customMcpEditor = customMcpEditor?.copy(
                            tools = customMcpEditor?.tools.orEmpty() + (tool to enabled),
                        )
                    },
                    onDismiss = {
                        customMcpEditorOpen = false
                        McpEditorGate.open.value = false
                        customMcpEditor = null
                    },
                    onSave = { profile, secret, clearSecret ->
                        customMcpEditorOpen = false
                        McpEditorGate.open.value = false
                        customMcpEditor = null
                        onSaveCustomMcpServer(profile, secret, clearSecret)
                    },
                    onRemove = editingId?.let { id ->
                        {
                            customMcpEditorOpen = false
                            McpEditorGate.open.value = false
                            customMcpEditor = null
                            onRemoveCustomMcpServer(id)
                        }
                    },
                    onTestConnection = editingId?.let { id -> { onTestCustomMcpServer(id) } },
                )
            }
        }
    }

    if (selectedTab == SettingsTab.Other && skillInspectionConfirm) {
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

    pendingHome?.takeIf { it in uiState.aqaraHomeChoices }?.let { home ->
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

    TextModelProfileEditorDialog(
        request = textModelEditor,
        onDismiss = { textModelEditor = null },
        onSave = { profile, apiKey ->
            textModelEditor = null
            onSaveTextModelProfile(profile, apiKey)
        },
    )

    val provider = editor
    if (provider != null) {
        CredentialEditor(
            provider = provider,
            status = when (provider) {
                Provider.Aqara -> uiState.aqara
                Provider.VoiceStt -> uiState.voiceStt
                Provider.VoiceTts -> uiState.voiceTts
                Provider.ModelBestVoice -> uiState.voiceModelBest
            },
            onDismiss = { editor = null },
            onSave = { endpoint, secret ->
                editor = null
                when (provider) {
                    Provider.Aqara -> onSaveAqara(secret)
                    Provider.VoiceStt -> onSaveVoiceStt(secret)
                    Provider.VoiceTts -> onSaveVoiceTts(secret)
                    Provider.ModelBestVoice -> onSaveVoiceModelBest(secret)
                }
            },
            onRemove = {
                editor = null
                when (provider) {
                    Provider.Aqara -> onRemoveAqara()
                    Provider.VoiceStt -> onRemoveVoiceStt()
                    Provider.VoiceTts -> onRemoveVoiceTts()
                    Provider.ModelBestVoice -> onRemoveVoiceModelBest()
                }
            },
        )
    }

    if (modelBestModelDialogOpen) {
        val currentRtId = if (uiState.voicePrefs.callProvider == VoiceCallProvider.MODELBEST_REALTIME_O5) {
            uiState.voicePrefs.modelBestRealtimeModel
        } else {
            uiState.voicePrefs.modelBestRealtimeO45Model
        }
        var modelInput by remember(modelBestModelDialogOpen, currentRtId) { mutableStateOf(currentRtId) }
        AlertDialog(
            onDismissRequest = { modelBestModelDialogOpen = false },
            title = { Text("设置面壁实时模型 ID") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "请填写与面壁控制台模型列表完全一致的模型 ID（区分大小写）。可点击下方已发现的模型直接填入：",
                        fontSize = 13.sp,
                    )
                    if (uiState.modelBestRealtimeModels.isNotEmpty()) {
                        uiState.modelBestRealtimeModels.forEach { discoveredId ->
                            TextButton(
                                onClick = { modelInput = discoveredId },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("选用：$discoveredId", modifier = Modifier.fillMaxWidth())
                            }
                        }
                    } else {
                        Text(
                            "暂无缓存列表，可先点击「读取面壁可用模型（/v1/models）」。常见示例：MiniCPM-o-4.5-Realtime",
                            fontSize = 12.sp,
                            color = palette.secondaryText,
                        )
                    }
                    OutlinedTextField(
                        value = modelInput,
                        onValueChange = { modelInput = it },
                        singleLine = true,
                        label = { Text("实时模型 ID") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = modelInput.trim()
                        if (trimmed.isNotEmpty()) {
                            onSaveModelBestRealtimeModelId(trimmed)
                        }
                        modelBestModelDialogOpen = false
                    },
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { modelBestModelDialogOpen = false }) { Text("取消") }
            },
        )
    }

}

@Composable
private fun SectionHeader(title: String, ready: Boolean, semanticsLabel: String? = null) {
    val palette = LocalV3Glass.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)
            .then(if (semanticsLabel != null) Modifier.semantics { contentDescription = semanticsLabel } else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(8.dp).clip(CircleShape)
                .background(if (ready) Color(0xFF22C55E) else Color(0xFFEF4444)),
        )
        Text(
            title,
            color = palette.onGlass,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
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
@OptIn(ExperimentalComposeUiApi::class)
internal fun SettingRow(
    title: String,
    subtitle: String,
    ready: Boolean? = null,
    badgeText: String? = null,
    badgeColor: Color? = null,
    testTag: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val palette = LocalV3Glass.current
    val tagged = if (testTag == null) {
        Modifier
    } else {
        Modifier.semantics { testTagsAsResourceId = true }.testTag(testTag)
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).then(tagged).settingsGlass(18.dp)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(start = 16.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingText(title, 15, 21)
                if (ready != null || badgeText != null) {
                    val resolvedText = badgeText ?: if (ready == true) "已配置成功" else "待配置"
                    val resolvedColor = badgeColor ?: if (ready == true) Color(0xFF22C55E) else Color(0xFFEF4444)
                    Box(
                        Modifier.clip(RoundedCornerShape(9.dp))
                            .background(resolvedColor.copy(alpha = 0.2f))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(
                            resolvedText,
                            color = resolvedColor,
                            fontSize = 11.sp,
                        )
                    }
                }
            }
            SettingText(subtitle, 12, 17, color = palette.secondaryText)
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
    onSave: (String, String) -> Unit,
    onRemove: () -> Unit,
) {
    var endpoint by remember(provider) { mutableStateOf("") }
    var secret by remember(provider) { mutableStateOf("") }
    var confirmingRemove by remember(provider) { mutableStateOf(false) }
    val clear = {
        endpoint = ""
        secret = ""
    }
    val close = {
        clear()
        onDismiss()
    }
    val activity = LocalContext.current.findActivity()
    val onBackground by androidx.compose.runtime.rememberUpdatedState({
        if (provider == Provider.Aqara) {
            secret = ""
            confirmingRemove = false
        } else close()
    })
    DisposableEffect(activity, provider) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) onBackground()
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose {
            activity?.lifecycle?.removeObserver(observer)
            clear()
        }
    }
    if (confirmingRemove) {
        AlertDialog(
            onDismissRequest = close,
            title = { Text("移除 ${provider.label} 凭据？") },
            text = { Text("此操作只清除本机保存的配置，不会在服务商处吊销密钥。") },
            confirmButton = { TextButton(onClick = { clear(); onRemove() }) { Text("移除") } },
            dismissButton = { TextButton(onClick = close) { Text("取消") } },
        )
    } else {
        val needsEndpoint = provider == Provider.Aqara
        val clipboard = LocalClipboardManager.current
        val aqara = remember(needsEndpoint, secret) { if (needsEndpoint) AqaraCredentialPaste.parse(secret) else null }
        AlertDialog(
            onDismissRequest = close,
            title = { Text("配置 ${provider.label}") },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(if (needsEndpoint) "粘贴 Aqara Agent 的整段 MCP 配置，或把服务地址和密钥一起粘贴。" else "仅保存到本机，不会自动连接。替换配置时需重新填写。")
                    OutlinedTextField(
                        value = secret,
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
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                    if (needsEndpoint) {
                        TextButton(onClick = { clipboard.getText()?.text?.let { secret = it } }) { Text("粘贴凭据") }
                    }
                    if (status != V3CredentialStatus.NotConfigured) {
                        TextButton(onClick = { clear(); confirmingRemove = true }) { Text("移除本机凭据") }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = if (needsEndpoint) aqara != null else secret.isNotBlank(),
                    onClick = {
                        val currentEndpoint = endpoint.trim()
                        val currentSecret = aqara?.token ?: secret.trim()
                        clear()
                        onSave(currentEndpoint, currentSecret)
                    },
                ) { Text("保存到本机") }
            },
            dismissButton = { TextButton(onClick = close) { Text("取消") } },
        )
    }
}

private tailrec fun Context.findActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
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
