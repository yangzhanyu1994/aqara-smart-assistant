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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.aqaraassistant.app.R
import com.aqaraassistant.app.storage.AiAutomationRule
import com.aqaraassistant.app.storage.AiCustomScene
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

/**
 * Full-screen adaptive "场景及自动化" screen combining:
 * 1) Aqara MCP Scenes
 * 2) AI-created custom scenes
 * 3) AI-created scheduled automations (with enable/disable, test run, delete)
 */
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
    aiAutomations: List<AiAutomationRule> = emptyList(),
    aiFeedback: String? = null,
    onRunAiScene: (AiCustomScene) -> Unit = {},
    onDeleteAiScene: (String) -> Unit = {},
    onToggleAutomation: (String, Boolean) -> Unit = { _, _ -> },
    onRunAutomationNow: (AiAutomationRule) -> Unit = {},
    onDeleteAutomation: (String) -> Unit = {},
) {
    val palette = LocalV3Glass.current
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
                ) { V3Text("‹  返回", 14, 20) }
                Spacer(Modifier.height(8.dp))
                V3Text("场景及自动化", 30, 42)
                V3Text("包含 Aqara 家庭场景，以及 AI 一句话创建的场景与定时自动化", 13, 18, color = palette.secondaryText)
                Spacer(Modifier.height(20.dp))

                val banner = aiFeedback?.takeIf { it.isNotBlank() }
                    ?: (state as? V3SceneUiState.Ready)?.feedback?.takeIf { it.isNotBlank() }
                if (banner != null) {
                    Box(
                        Modifier.fillMaxWidth().homeGlass(16.dp, highContrast)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        V3Text(banner, 13, 18, color = if (palette.isDark) Color(0xFFC5E9F4) else Color(0xFF0E6B4C))
                    }
                    Spacer(Modifier.height(14.dp))
                }

                // 1) Aqara MCP Scenes
                V3Text("Aqara 家庭场景（MCP）", 15, 21, color = palette.onGlass)
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (state) {
                        V3SceneUiState.AwaitingCatalog -> SceneRow(
                            "场景尚未加载", if (canLoad) "点击下方按钮同步家庭场景。" else "请先连接 Aqara 家庭。", highContrast,
                        )
                        V3SceneUiState.Loading ->
                            V3Text("正在加载场景…", 13, 18, color = palette.secondaryText)
                        V3SceneUiState.ConfirmedEmpty ->
                            SceneRow("暂无场景", "Aqara 返回的场景列表为空。", highContrast)
                        is V3SceneUiState.Ready -> state.scenes.forEach { scene ->
                            val running = state.runningSceneId == scene.id
                            SceneRow(
                                title = scene.name,
                                detail = if (running) "正在执行…" else "单击直接执行",
                                highContrast = highContrast,
                                onClick = if (state.runningSceneId == null) { { onRunScene(scene) } } else null,
                            )
                        }
                        is V3SceneUiState.Failed -> SceneRow("加载场景失败", state.message, highContrast)
                    }
                    TextButton(enabled = canLoad && state != V3SceneUiState.Loading, onClick = onLoad) {
                        Text("加载场景")
                    }
                }

                // 2) AI Custom Scenes
                Spacer(Modifier.height(16.dp))
                V3Text("AI 配置场景", 15, 21, color = palette.onGlass)
                Spacer(Modifier.height(10.dp))
                if (aiScenes.isEmpty()) {
                    SceneRow(
                        "暂无 AI 场景",
                        "在 AI 中直接说：“设置会客模式，客厅所有灯光色温4500K、亮度80”",
                        highContrast,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        aiScenes.forEach { scene ->
                            val detail = scene.actions.joinToString("；") { it.summary() }
                                .ifBlank { scene.description.ifBlank { "单击直接执行" } }
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 74.dp).homeGlass(18.dp, highContrast)
                                    .clickable(role = Role.Button) { onRunAiScene(scene) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    V3Text("✦ ${scene.name}", 16, 22, maxLines = 1)
                                    V3Text(detail, 12, 17, color = palette.secondaryText, maxLines = 3)
                                }
                                Box(
                                    Modifier.clip(RoundedCornerShape(10.dp))
                                        .background(palette.chipFill)
                                        .clickable(role = Role.Button) { onDeleteAiScene(scene.id) }
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                ) {
                                    V3Text("删除", 11, 15, color = Color(0xFFEF4444))
                                }
                            }
                        }
                    }
                }

                // 3) AI Scheduled Automations
                Spacer(Modifier.height(20.dp))
                V3Text("AI 定时自动化", 15, 21, color = palette.onGlass)
                Spacer(Modifier.height(10.dp))
                if (aiAutomations.isEmpty()) {
                    SceneRow(
                        "暂无定时自动化",
                        "在 AI 中直接说：“早上8点叫我起床，主卧床下灯带亮度25%，10分钟后关闭”",
                        highContrast,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        aiAutomations.forEach { rule ->
                            val schedule = "${rule.timeHHmm} · " + if (rule.repeatDaily) "每天" else "仅一次"
                            val steps = buildList {
                                rule.wakeUpMessage?.takeIf { it.isNotBlank() }?.let { add("播报：$it") }
                                rule.actions.forEach { add(it.summary()) }
                            }.joinToString("；")
                            Column(
                                Modifier.fillMaxWidth().homeGlass(18.dp, highContrast)
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        V3Text("⏰ ${rule.name}", 16, 22, maxLines = 1)
                                        V3Text(schedule, 12, 16, color = if (palette.isDark) Color(0xFFC5E9F4) else Color(0xFF2563EB))
                                    }
                                    Box(
                                        Modifier.clip(RoundedCornerShape(12.dp))
                                            .background(if (rule.enabled) Color(0x3322C55E) else palette.chipFill)
                                            .clickable(role = Role.Button) { onToggleAutomation(rule.id, !rule.enabled) }
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                    ) {
                                        V3Text(
                                            if (rule.enabled) "已开启" else "已暂停",
                                            12, 16,
                                            color = if (rule.enabled) Color(0xFF22C55E) else palette.secondaryText,
                                        )
                                    }
                                }
                                if (steps.isNotBlank()) {
                                    V3Text(steps, 12, 17, color = palette.secondaryText, maxLines = 4)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Box(
                                        Modifier.clip(RoundedCornerShape(10.dp))
                                            .background(palette.chipFill)
                                            .clickable(role = Role.Button) { onRunAutomationNow(rule) }
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                    ) {
                                        V3Text("立即测试", 11, 15, color = palette.onGlass)
                                    }
                                    Box(
                                        Modifier.clip(RoundedCornerShape(10.dp))
                                            .background(palette.chipFill)
                                            .clickable(role = Role.Button) { onDeleteAutomation(rule.id) }
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                    ) {
                                        V3Text("删除", 11, 15, color = Color(0xFFEF4444))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            HomeNavigation(onSelectDestination, highContrast, Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun SceneRow(
    title: String,
    detail: String,
    highContrast: Boolean,
    onClick: (() -> Unit)? = null,
) {
    val palette = LocalV3Glass.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).homeGlass(18.dp, highContrast)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            V3Text(title, 16, 23, maxLines = 2)
            Spacer(Modifier.height(3.dp))
            V3Text(detail, 12, 17, color = palette.secondaryText, maxLines = 3)
        }
        if (onClick != null) {
            V3Text("▶", 16, 20, color = if (palette.isDark) Color(0xFFC5E9F4) else Color(0xFF2563EB))
        }
    }
}
