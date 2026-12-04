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

internal sealed interface V3SceneUiState {
    /** No verified provider catalog. Do not present the empty-state claim "no scenes". */
    data object AwaitingCatalog : V3SceneUiState
    data object ConfirmedEmpty : V3SceneUiState
    data class ReadOnly(val rows: List<V3SceneDisplayRow>) : V3SceneUiState
}

/** Display-only value: no provider identifier, tool handle, schedule inference, or write callback. */
internal data class V3SceneDisplayRow(val title: String, val summary: String?) {
    override fun toString() = "V3SceneDisplayRow(redacted)"
}

/** Figma 15:130. The example data is not part of the runtime design asset. */
@Composable
internal fun V3SceneScreen(
    state: V3SceneUiState,
    onBack: () -> Unit,
    onSelectDestination: (V3Destination) -> Unit,
    modifier: Modifier = Modifier,
    highContrast: Boolean = false,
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
                    V3Text("让家适应你的生活节奏", 13, 18, color = secondary)
                    Spacer(Modifier.height(43.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (state) {
                            V3SceneUiState.AwaitingCatalog -> SceneRow(
                                "暂无已核验的场景数据", "场景读取还未接通，不会运行任何场景。", highContrast,
                            )
                            V3SceneUiState.ConfirmedEmpty -> SceneRow(
                                "暂无场景", "场景服务已确认列表为空。", highContrast,
                            )
                            is V3SceneUiState.ReadOnly -> state.rows.forEach {
                                SceneRow(it.title, it.summary ?: "已读取 · 仅浏览", highContrast)
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, bottom = 21.dp)
                        .heightIn(min = 52.dp).homeGlass(26.dp, highContrast).padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    V3Text("＋  用 AI 创建场景 · 暂不可用", 16, 24, color = secondary)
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
private fun SceneRow(title: String, detail: String, highContrast: Boolean) {
    Column(Modifier.fillMaxWidth().heightIn(min = 72.dp).homeGlass(18.dp, highContrast)
        .padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.Center) {
        V3Text(title, 16, 23, maxLines = 2)
        Spacer(Modifier.height(3.dp))
        V3Text(detail, 12, 17, color = Color(0xFFD4E0E7), maxLines = 3)
    }
}
