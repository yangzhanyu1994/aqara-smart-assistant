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
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.aqaraassistant.app.R
import com.aqaraassistant.designsystem.V3Destination
import com.aqaraassistant.designsystem.V3Glass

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

/** Figma 15:130. Single tap on any synced scene executes it directly via Aqara MCP. */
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
) {
    val secondary = Color(0xFFD4E0E7)
    Box(modifier.fillMaxSize().background(V3Glass.ContrastFill), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = 520.dp).fillMaxSize().clip(RoundedCornerShape(36.dp))) {
            if (!highContrast) {
                val room = painterResource(R.drawable.v3_room)
                SceneRoomArt(room, Modifier.matchParentSize())
                SceneRoomArt(
                    room,
                    Modifier.matchParentSize().drawWithCache {
                        val inset = 8.dp.toPx()
                        val radius = 34.dp.toPx()
                        val path = Path().apply {
                            addRoundRect(RoundRect(inset, inset, size.width - inset, size.height - inset,
                                CornerRadius(radius)))
                        }
                        onDrawWithContent { clipPath(path) { this@onDrawWithContent.drawContent() } }
                    }.blur(9.dp, BlurredEdgeTreatment.Unbounded),
                )
            }
            Box(Modifier.matchParentSize().padding(8.dp).homeGlass(34.dp, highContrast))
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start = 28.dp, end = 28.dp, top = 26.dp, bottom = 16.dp)) {
                    Box(
                        Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onBack),
                        contentAlignment = Alignment.CenterStart,
                    ) { V3Text("‹  返回", 14, 20) }
                    Spacer(Modifier.height(10.dp))
                    V3Text("生活场景", 30, 42)
                    V3Text("单击场景卡片即可直接执行", 13, 18, color = secondary)
                    Spacer(Modifier.height(28.dp))
                    if (state is V3SceneUiState.Ready && !state.feedback.isNullOrBlank()) {
                        Box(
                            Modifier.fillMaxWidth().homeGlass(16.dp, highContrast)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            V3Text(state.feedback, 13, 18, color = Color(0xFFC5E9F4))
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (state) {
                            V3SceneUiState.AwaitingCatalog -> SceneRow(
                                "场景尚未加载", if (canLoad) "点击下方按钮同步家庭场景。" else "请先连接 Aqara 家庭。", highContrast,
                            )
                            V3SceneUiState.Loading ->
                                V3Text("正在加载场景…", 13, 18, color = secondary)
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
                }
                HomeNavigation(onSelectDestination, highContrast, Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

@Composable
private fun SceneRoomArt(room: Painter, modifier: Modifier) {
    Box(modifier) {
        Image(room, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(Color(0xFF10151B).copy(alpha = 0.47f)))
    }
}

@Composable
private fun SceneRow(
    title: String,
    detail: String,
    highContrast: Boolean,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).homeGlass(18.dp, highContrast)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            V3Text(title, 16, 23, maxLines = 2)
            Spacer(Modifier.height(3.dp))
            V3Text(detail, 12, 17, color = Color(0xFFD4E0E7), maxLines = 3)
        }
        if (onClick != null) {
            V3Text("▶", 16, 20, color = Color(0xFFC5E9F4))
        }
    }
}
