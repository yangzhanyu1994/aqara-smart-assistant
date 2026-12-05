package com.aqaraassistant.app.settings

import android.net.Uri
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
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
import com.aqaraassistant.app.R
import com.aqaraassistant.app.security.GeminiTextCredential
import com.aqaraassistant.designsystem.V3Destination
import com.aqaraassistant.designsystem.V3Glass
import host.LocalExecutionEntry
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import skills.LocalSkillCatalog
import skills.LocalSkillInspection
import skills.LocalSkillImportResult
import com.aqaraassistant.app.security.AqaraCredentialPaste
import com.aqaraassistant.app.storage.HiddenDeviceRecord
import com.aqaraassistant.app.storage.VoicePreferences
import host.LocalExecutionStatus
import mcp.AqaraCatalogHome
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class V3CredentialStatus(internal val label: String) {
    NotConfigured("未配置"),
    SavedLocally("已保存到本机 · 未验证"),
    Verified("已验证"),
    Unavailable("凭据暂不可用"),
}

/** Pass only display data and verified capability facts, never credential values. */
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
    val manualExecutionEntries: List<LocalExecutionEntry> = emptyList(),
)

private enum class Pane(val title: String, val subtitle: String) {
    Profile("我的", "未连接家庭"),
    Models("模型与 API", "选择你的智能助手"),
    HomeConnection("家庭连接", "MCP 服务与设备工具"),
    Voice("声音", "让对话更自然"),
    Execution("执行记录", "真实设备反馈 · 仅本次会话"),
    Skills("本地技能", "只读目录 · 本次设置会话"),
}

private enum class Provider(val label: String) {
    Aqara("Aqara MCP"), DeepSeek("DeepSeek"), Gemini("Gemini"), VoiceStt("豆包实时语音识别"), VoiceTts("豆包流式语音合成"),
}
private val SecondaryText = Color(0xFFD4E0E7)
private val ExecutionTime = DateTimeFormatter.ofPattern("HH:mm")

/**
 * V3 Figma 15:161, 15:194, 15:225 and 15:256. The owner performs storage and any explicit
 * provider verification; neither composition nor saving starts a connection or invokes a tool.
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
    onTestVoicePlayback: (() -> Unit)? = null,
    initialOpenHomeConnection: Boolean = false,
) {
    var pane by remember(initialOpenHomeConnection) {
        mutableStateOf(if (initialOpenHomeConnection) Pane.HomeConnection else Pane.Profile)
    }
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
        if (pane == Pane.Profile) onSelectDestination(V3Destination.Home) else pane = Pane.Profile
    }
    BackHandler(enabled = editor == null && pendingHome == null && !skillInspectionConfirm, onBack = onBack)
    val scroll = androidx.compose.runtime.key(pane) { rememberScrollState() }

    Box(modifier.fillMaxSize().background(V3Glass.ContrastFill), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = 520.dp).fillMaxSize().clip(RoundedCornerShape(36.dp))) {
            val art = painterResource(R.drawable.v3_room)
            SettingsBackdrop(art, Modifier.matchParentSize())
            Box(Modifier.matchParentSize().padding(8.dp).clip(RoundedCornerShape(34.dp))) {
                SettingsBackdrop(
                    art,
                    Modifier.matchParentSize().layoutFullFrameArt(8.dp)
                        .blur(9.dp, BlurredEdgeTreatment.Unbounded),
                )
            }
            Box(Modifier.matchParentSize().padding(8.dp).settingsGlass(34.dp))

            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
                        .padding(start = 28.dp, end = 28.dp, top = 26.dp, bottom = 16.dp),
                ) {
                    Box(
                        Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onBack),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        SettingText("‹  返回", 14, 20)
                    }
                    Spacer(Modifier.height(10.dp))
                    SettingText(pane.title, 30, 42)
                    SettingText(
                        if (pane == Pane.Profile) uiState.homeLabel ?: pane.subtitle else pane.subtitle,
                        13, 18, color = SecondaryText,
                    )
                    Spacer(Modifier.height(42.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (pane) {
                            Pane.Profile -> {
                                SettingRow("AI 模型与 API", "多模型接入与默认模型") { pane = Pane.Models }
                                SettingRow("家庭连接 · MCP", "服务、设备工具与隐藏块管理") { pane = Pane.HomeConnection }
                                SettingRow("声音与语音识别", "豆包实时语音 · 音色 · 连续通话") { pane = Pane.Voice }
                                SettingRow("权限与安全", "本机加密保存 · 凭据不入日志")
                                SettingRow("执行记录", "设备操作反馈 · 仅本次会话") { pane = Pane.Execution }
                                SettingRow("本地技能", "导入 SKILL.md · 不执行脚本") { pane = Pane.Skills }
                            }
                            Pane.Models -> {
                                SettingRow("DeepSeek", "语音回复使用 · ${uiState.deepSeek.label}") { editor = Provider.DeepSeek }
                                SettingRow("Gemini", "仅文字 · ${uiState.gemini.label}") { editor = Provider.Gemini }
                                SettingRow("当前文字模型：${uiState.textProvider.label}", "文字对话与智能家居工具调用共用此模型")
                                SettingAction("切换文字模型为 Gemini", "请先保存 Gemini 配置",
                                    { onChooseTextProvider(TextProvider.Gemini) }.takeIf {
                                        uiState.gemini in setOf(V3CredentialStatus.SavedLocally, V3CredentialStatus.Verified)
                                    })
                                SettingRow("切换文字模型为 DeepSeek", "不会改变语音配置") { onChooseTextProvider(TextProvider.DeepSeek) }
                                SettingRow("OpenAI", "API Key · 暂不支持配置")
                                SettingRow("Claude", "API Key · 暂不支持配置")
                                SettingRow("自定义服务", "Base URL / Model ID · 暂不支持配置")
                            }
                            Pane.HomeConnection -> {
                                val openAqara = { editor = Provider.Aqara }
                                SettingRow("Aqara MCP", uiState.aqara.label, openAqara.takeUnless { uiState.aqaraBusy })
                                uiState.aqaraConnectionHint?.let { SettingText(it, 13, 18, color = SecondaryText) }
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
                                    SettingText("已隐藏的设备块（点击恢复显示）", 13, 18, color = SecondaryText)
                                    for (hidden in uiState.hiddenDevices) {
                                        SettingRow(hidden.displayName, "已隐藏 · 点击恢复到首页") {
                                            onUnhideDevice(hidden.stableId)
                                        }
                                    }
                                }
                            }
                            Pane.Skills -> LocalSkillsContent(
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
                            Pane.Execution -> {
                                if (uiState.manualExecutionEntries.isEmpty()) {
                                    SettingRow("暂无执行记录", "经你确认的手动设备操作会显示在这里。")
                                } else {
                                    for (entry in uiState.manualExecutionEntries) {
                                        val time = ExecutionTime.format(entry.completedAt.atZone(ZoneId.systemDefault()))
                                        val outcome = when (entry.status) {
                                            LocalExecutionStatus.VERIFIED -> "确认成功"
                                            LocalExecutionStatus.NOT_SENT -> "未发送"
                                            LocalExecutionStatus.UNVERIFIED -> "结果未核实"
                                        }
                                        SettingRow("手动设备操作 · $outcome", time)
                                    }
                                }
                            }
                            Pane.Voice -> {
                                SettingRow("语音识别 STT", "豆包实时语音 · ${uiState.voiceStt.label}") { editor = Provider.VoiceStt }
                                SettingRow("豆包流式 TTS", "仅本机配置 · ${uiState.voiceTts.label}") { editor = Provider.VoiceTts }
                                val currentSpeaker = VoicePreferences.Speakers.firstOrNull {
                                    it.id == uiState.voicePrefs.speakerId
                                } ?: VoicePreferences.Speakers.first()
                                SettingRow(
                                    "播报音色",
                                    "${currentSpeaker.label} · 点击切换",
                                ) {
                                    val list = VoicePreferences.Speakers
                                    val next = list[(list.indexOf(currentSpeaker) + 1) % list.size]
                                    onSelectSpeaker(next.id)
                                }
                                SettingRow(
                                    "连续语音通话",
                                    if (uiState.voicePrefs.continuousCall) "已开启 · 播报结束后自动继续听下一句" else "已关闭 · 单轮对话",
                                ) { onToggleContinuousCall(!uiState.voicePrefs.continuousCall) }
                                SettingRow(
                                    "自动播报结果",
                                    if (uiState.voicePrefs.autoSpeak) "已开启 · 通话中自动朗读 AI 与设备结果" else "已关闭",
                                ) { onToggleAutoSpeak(!uiState.voicePrefs.autoSpeak) }
                                SettingRow(
                                    "语音打断",
                                    if (uiState.voicePrefs.allowInterrupt) "已开启 · 播报中可随时打断" else "已关闭",
                                ) { onToggleAllowInterrupt(!uiState.voicePrefs.allowInterrupt) }
                                uiState.voiceTestHint?.let { SettingText(it, 13, 18, color = SecondaryText) }
                            }
                        }
                    }
                    if (pane != Pane.Profile) Spacer(Modifier.height(48.dp))
                    when (pane) {
                        Pane.Profile, Pane.Execution, Pane.Skills -> Unit
                        Pane.Models -> SettingAction("＋  添加模型服务", "目前仅可配置 DeepSeek") {
                            editor = Provider.DeepSeek
                        }
                        Pane.HomeConnection -> SettingAction(
                            "测试连接",
                            if (uiState.aqaraBusy) "正在处理…" else "请先保存 Aqara 凭据",
                            onTestAqara.takeIf {
                                !uiState.aqaraBusy && (uiState.aqara == V3CredentialStatus.SavedLocally ||
                                    uiState.aqara == V3CredentialStatus.Verified)
                            },
                        )
                        Pane.Voice -> SettingAction(
                            "测试豆包播报",
                            "请先保存豆包流式 TTS 凭据",
                            onTestVoicePlayback.takeIf {
                                uiState.voiceTts == V3CredentialStatus.SavedLocally ||
                                    uiState.voiceTts == V3CredentialStatus.Verified
                            },
                        )
                    }
                }
                if (pane == Pane.Profile || pane == Pane.Execution) {
                    SettingsNavigation(
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                        onSelect = { if (it != V3Destination.Profile) onSelectDestination(it) },
                    )
                }
            }
        }
    }
    if (pane == Pane.Skills && skillInspectionConfirm) {
        AlertDialog(
            onDismissRequest = { skillInspectionConfirm = false },
            title = { Text("检查本机目录？") },
            text = { Text("只统计本次会话里的目录条数。不执行导入的技能，不联网或访问设备。") },
            confirmButton = { TextButton(onClick = {
                skillInspectionConfirm = false
                val current = skills
                skillScope.launch {
                    val count = LocalSkillInspection.countEntries(current, confirmed = true)
                    skillInspectionStatus = if (count != null) "本机只读检查完成：${count} 条" else "未完成本机目录检查"
                }
            }) { Text("确认检查") } },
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
    SettingRow("选择 SKILL.md", "仅显示名称和版本，不执行或发送给模型", onChooseFile.takeUnless { importing })
    if (importing) SettingText("正在读取文档…", 13, 20)
    if (notice != null) SettingText(notice, 13, 20)
    SettingRow("检查本机技能目录", "仅统计条数 · 需要确认", onInspect.takeUnless { importing })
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
private fun SettingsBackdrop(art: Painter, modifier: Modifier) {
    Box(modifier) {
        Image(art, contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        Box(Modifier.matchParentSize().background(V3Glass.RoomScrim))
    }
}

// The inset only clips the frosted pass; the crop stays aligned to the full-frame art beneath it.
private fun Modifier.layoutFullFrameArt(inset: Dp): Modifier =
    this.layout { measurable, constraints ->
        val padding = inset.roundToPx()
        val child = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(
            constraints.maxWidth + padding * 2, constraints.maxHeight + padding * 2,
        ))
        layout(constraints.maxWidth, constraints.maxHeight) { child.place(-padding, -padding) }
    }

@Composable
private fun SettingRow(title: String, subtitle: String, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).settingsGlass(18.dp)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(start = 16.dp, end = 24.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SettingText(title, 16, 22)
            SettingText(subtitle, 12, 17, color = SecondaryText)
        }
        if (onClick != null) SettingText("›", 20, 28)
    }
}

@Composable
private fun SettingAction(label: String, unavailable: String, onClick: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).settingsGlass(26.dp)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        SettingText(label, 16, 22, color = if (onClick != null) V3Glass.OnGlass else SecondaryText)
        if (onClick == null) SettingText(unavailable, 12, 17, color = SecondaryText)
    }
}

@Composable
private fun SettingsNavigation(modifier: Modifier, onSelect: (V3Destination) -> Unit) {
    Row(
        modifier.padding(start = 48.dp, end = 48.dp, bottom = 8.dp)
            .widthIn(max = 294.dp).fillMaxWidth().heightIn(min = 58.dp)
            .settingsGlass(29.dp).selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(V3Destination.Home to "家", V3Destination.Assistant to "AI", V3Destination.Profile to "我的")
            .forEach { (tab, label) ->
                Box(
                    Modifier.weight(1f).heightIn(min = 58.dp)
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
    // Deliberately not saveable, hoisted, or initialized from stored values.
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
                        // Clear the temporary Compose values before handing off to local storage.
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

private fun Modifier.settingsGlass(corner: Dp): Modifier {
    val shape = RoundedCornerShape(corner)
    return shadow(6.dp, shape, ambientColor = V3Glass.Shadow, spotColor = V3Glass.Shadow)
        .clip(shape).background(V3Glass.Fill).border(V3Glass.BorderWidth, V3Glass.Border, shape)
}

@Composable
private fun SettingText(
    value: String,
    size: Int,
    lineHeight: Int,
    color: Color = V3Glass.OnGlass,
) {
    Text(value, color = color, fontSize = size.sp, lineHeight = lineHeight.sp, letterSpacing = 0.sp)
}
