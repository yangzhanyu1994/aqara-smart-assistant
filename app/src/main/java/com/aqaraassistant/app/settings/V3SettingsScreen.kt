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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.aqaraassistant.app.R
import com.aqaraassistant.app.security.AqaraCredentialPaste
import com.aqaraassistant.app.security.GeminiTextCredential
import android.content.Intent
import android.provider.Settings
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

enum class TextProvider(val label: String, val storageKey: String) {
    DeepSeek("DeepSeek", "deepseek"), Gemini("Gemini", "gemini"),
}

data class V3SettingsUiState(
    val homeLabel: String? = null,
    val aqara: V3CredentialStatus = V3CredentialStatus.NotConfigured,
    val deepSeek: V3CredentialStatus = V3CredentialStatus.NotConfigured,
    val gemini: V3CredentialStatus = V3CredentialStatus.NotConfigured,
    val textProvider: TextProvider = TextProvider.DeepSeek,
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
)

private enum class SettingsTab(val label: String, val semanticsLabel: String) {
    Models("模型配置", "AI 模型与 API"),
    HomeMcp("家庭 MCP", "家庭连接 · MCP"),
    Other("其他设置", "执行记录"),
}

private enum class Provider(val label: String) {
    Aqara("Aqara MCP"), DeepSeek("DeepSeek"), Gemini("Gemini"), VoiceStt("豆包实时语音识别"), VoiceTts("豆包流式语音合成"),
}

private val ExecutionTime = DateTimeFormatter.ofPattern("HH:mm")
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
    onSaveDeepSeek: (apiKey: String) -> Unit,
    onRemoveDeepSeek: () -> Unit,
    onSaveGemini: (String, String) -> Unit,
    onRemoveGemini: () -> Unit,
    onChooseTextProvider: (TextProvider) -> Unit,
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
    onSelectThemeMode: (ThemePreference) -> Unit = {},
    onDeleteMemoryTriple: (String) -> Unit = {},
    onClearMemoryGraph: () -> Unit = {},
    onTestVoicePlayback: (() -> Unit)? = null,
    initialOpenHomeConnection: Boolean = false,
) {
    val palette = LocalV3Glass.current
    var selectedTab by remember(initialOpenHomeConnection) {
        mutableStateOf(if (initialOpenHomeConnection) SettingsTab.HomeMcp else SettingsTab.Models)
    }
    var tabBackConsumed by remember { mutableStateOf(false) }
    var pendingHome by remember { mutableStateOf<AqaraCatalogHome?>(null) }
    var editor by remember { mutableStateOf<Provider?>(null) }
    var skills by remember { mutableStateOf(LocalSkillCatalog()) }
    var skillNotice by remember { mutableStateOf<String?>(null) }
    var skillInspectionConfirm by remember { mutableStateOf(false) }
    var skillInspectionStatus by remember { mutableStateOf<String?>(null) }
    var skillImporting by remember { mutableStateOf(false) }
    val skillContext = LocalContext.current.applicationContext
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

    // Readiness calculation
    val workModelReady = uiState.deepSeek in UsableStatuses || uiState.gemini in UsableStatuses
    val sttReady = uiState.voiceStt in UsableStatuses
    val ttsReady = uiState.voiceTts in UsableStatuses
    val mcpReady = uiState.aqara == V3CredentialStatus.Verified
    val missingItems = buildList {
        if (!workModelReady) add("工作模型")
        if (!sttReady) add("语音识别模型")
        if (!ttsReady) add("语音实时交互模型")
        if (!mcpReady) add("家庭 MCP")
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
                        SettingText("我的", 28, 36)
                        SettingText(
                            uiState.homeLabel ?: "未连接家庭",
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
                            if (allReady) "配置就绪 · 全部服务可用" else "配置未完成（缺少 ${missingItems.size} 项）",
                            15, 20,
                            color = palette.onGlass,
                        )
                        SettingText(
                            if (allReady) "工作模型、豆包语音识别/实时交互与家庭 MCP 均已就绪。"
                            else "缺少：${missingItems.joinToString("、")}",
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
                                .semantics { contentDescription = tab.semanticsLabel }
                                .selectable(active, role = Role.Tab, onClick = {
                                    selectedTab = tab
                                    tabBackConsumed = true
                                }),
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

                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (selectedTab) {
                        SettingsTab.Models -> {
                            // 1. 工作模型
                            SectionHeader("1. 工作模型", workModelReady)
                            SettingRow(
                                "DeepSeek",
                                "默认工作模型 · ${uiState.deepSeek.label}",
                                ready = uiState.deepSeek in UsableStatuses,
                            ) { editor = Provider.DeepSeek }
                            SettingRow(
                                "Gemini",
                                "备选工作模型 · ${uiState.gemini.label}",
                                ready = uiState.gemini in UsableStatuses,
                            ) { editor = Provider.Gemini }
                            SettingRow("当前文字模型：${uiState.textProvider.label}", "文字对话与智能家居控制共用")
                            SettingAction(
                                "切换文字模型为 Gemini",
                                "请先保存 Gemini 配置",
                                { onChooseTextProvider(TextProvider.Gemini) }.takeIf { uiState.gemini in UsableStatuses },
                            )
                            SettingRow("切换文字模型为 DeepSeek", "切换后立即生效") {
                                onChooseTextProvider(TextProvider.DeepSeek)
                            }

                            Spacer(Modifier.height(6.dp))
                            // 2. 语音识别模型
                            SectionHeader("2. 语音识别模型", sttReady)
                            SettingRow(
                                "语音识别 STT",
                                "豆包实时语音 · ${uiState.voiceStt.label}",
                                ready = sttReady,
                            ) { editor = Provider.VoiceStt }

                            Spacer(Modifier.height(6.dp))
                            // 3. 语音实时交互模型
                            SectionHeader("3. 语音实时交互模型", ttsReady)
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
                            uiState.voiceTestHint?.let { SettingText(it, 13, 18, color = palette.secondaryText) }
                            SettingAction(
                                "测试豆包播报",
                                "请先保存豆包流式 TTS 凭据",
                                onTestVoicePlayback.takeIf { ttsReady },
                            )
                        }

                        SettingsTab.HomeMcp -> {
                            SectionHeader("Aqara 家庭 MCP", mcpReady, semanticsLabel = "家庭连接")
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

                        SettingsTab.Other -> {
                            SectionHeader("主题与外观", ready = true)
                            SettingRow("磨砂玻璃主题", "${uiState.voicePrefs.themeMode.label} · 点击切换") {
                                val modes = ThemePreference.entries
                                val next = modes[(modes.indexOf(uiState.voicePrefs.themeMode) + 1) % modes.size]
                                onSelectThemeMode(next)
                            }

                            Spacer(Modifier.height(4.dp))
                            SectionHeader("权限与安全", ready = true)
                            SettingRow("权限与安全", "所有凭据仅在本机加密保存，不写入日志或仓库")

                            Spacer(Modifier.height(4.dp))
                            SectionHeader("执行记录", ready = true)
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

                            Spacer(Modifier.height(4.dp))
                            SectionHeader("手机数字助手", ready = true)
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

                            Spacer(Modifier.height(4.dp))
                            SectionHeader("记忆偏好知识图谱（${uiState.memoryTriples.size} 条）", ready = true)
                            if (uiState.memoryTriples.isEmpty()) {
                                SettingRow("暂无偏好记忆", "AI 会在对话和场景配置中自动记住你的灯光、作息和房间偏好。")
                            } else {
                                for (triple in uiState.memoryTriples.take(12)) {
                                    SettingRow(
                                        triple.displayLine(),
                                        "分类：${triple.category} · 点击删除此条记忆",
                                    ) { onDeleteMemoryTriple(triple.id) }
                                }
                                SettingRow("清空全部偏好图谱", "仅清除本机记忆偏好，不影响设备凭据") {
                                    onClearMemoryGraph()
                                }
                            }

                            Spacer(Modifier.height(4.dp))
                            SectionHeader("本地技能", ready = true)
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
                }
            }

            SettingsNavigation(
                modifier = Modifier.align(Alignment.CenterHorizontally),
                onSelect = { if (it != V3Destination.Profile) onSelectDestination(it) },
            )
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

    val provider = editor
    if (provider != null) {
        CredentialEditor(
            provider = provider,
            status = when (provider) {
                Provider.Aqara -> uiState.aqara
                Provider.DeepSeek -> uiState.deepSeek
                Provider.Gemini -> uiState.gemini
                Provider.VoiceStt -> uiState.voiceStt
                Provider.VoiceTts -> uiState.voiceTts
            },
            onDismiss = { editor = null },
            onSave = { endpoint, secret ->
                editor = null
                when (provider) {
                    Provider.Aqara -> onSaveAqara(secret)
                    Provider.DeepSeek -> onSaveDeepSeek(secret)
                    Provider.Gemini -> onSaveGemini(endpoint, secret)
                    Provider.VoiceStt -> onSaveVoiceStt(secret)
                    Provider.VoiceTts -> onSaveVoiceTts(secret)
                }
            },
            onRemove = {
                editor = null
                when (provider) {
                    Provider.Aqara -> onRemoveAqara()
                    Provider.DeepSeek -> onRemoveDeepSeek()
                    Provider.Gemini -> onRemoveGemini()
                    Provider.VoiceStt -> onRemoveVoiceStt()
                    Provider.VoiceTts -> onRemoveVoiceTts()
                }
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
private fun SettingRow(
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
            SettingText(subtitle, 12, 17, color = palette.secondaryText)
        }
        if (onClick != null) SettingText("›", 20, 28)
    }
}

@Composable
private fun SettingAction(label: String, unavailable: String, onClick: (() -> Unit)? = null) {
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
        listOf(V3Destination.Home to "家", V3Destination.Assistant to "AI", V3Destination.Profile to "我的")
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
        val validGemini = provider != Provider.Gemini || GeminiTextCredential.create(endpoint, secret) != null
        AlertDialog(
            onDismissRequest = close,
            title = { Text("配置 ${provider.label}") },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(if (needsEndpoint) "粘贴 Aqara Agent 的整段 MCP 配置，或把服务地址和密钥一起粘贴。" else "仅保存到本机，不会自动连接。替换配置时需重新填写。")
                    if (provider == Provider.Gemini) {
                        OutlinedTextField(
                            value = endpoint,
                            onValueChange = { endpoint = it },
                            label = { Text("Gemini 模型 ID") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                    }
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
                    enabled = if (needsEndpoint) aqara != null else secret.isNotBlank() && validGemini,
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
private fun Modifier.settingsGlass(corner: Dp): Modifier {
    val palette = LocalV3Glass.current
    val shape = RoundedCornerShape(corner)
    return shadow(6.dp, shape, ambientColor = palette.shadow, spotColor = palette.shadow)
        .clip(shape).background(palette.cardFill).border(V3Glass.BorderWidth, palette.cardBorder, shape)
}

@Composable
private fun SettingText(
    value: String,
    size: Int,
    lineHeight: Int,
    color: Color = LocalV3Glass.current.onGlass,
) {
    Text(value, color = color, fontSize = size.sp, lineHeight = lineHeight.sp, letterSpacing = 0.sp)
}
