package com.aqaraassistant.app.assist

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqaraassistant.designsystem.LocalV3Glass
import com.aqaraassistant.designsystem.V3GlassPalette

/**
 * Paparazzi-only layout port of Mika [com.wangzan101.mika.capsule.CapsuleCardContent]:
 * [CardShape] 22.dp, [CardWidth] 322.dp, header row (28.dp logo + title/sub + close).
 */
@Composable
internal fun MikaCapsuleCardReference(
    title: String,
    status: String,
    body: String?,
    modifier: Modifier = Modifier,
) {
    val cardShape = RoundedCornerShape(AssistCardCorner)
    val ink = Color(0xFF1C1C1E)
    val ink3 = Color(0xFF6B7280)
    val surface = Color(0xF5F7FAFC)
    Column(
        modifier
            .width(AssistCardStandardWidth)
            .clip(cardShape)
            .background(surface)
            .border(1.dp, Color(0x22000000), cardShape)
            .padding(12.dp),
    ) {
        MikaReferenceHeader(title, status, ink, ink3)
        body?.takeIf { it.isNotBlank() }?.let { line ->
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFFE8ECF2))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(
                    line,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    color = ink,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        MikaReferenceActionRow()
    }
}

@Composable
private fun MikaReferenceHeader(title: String, status: String, ink: Color, ink3: Color) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF111827)),
        )
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 14.5.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.SemiBold,
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                status,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = ink3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text("✕", color = ink3, fontSize = 18.sp)
    }
}

@Composable
private fun ColumnScope.MikaReferenceActionRow() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0x33DC2626))
                .padding(vertical = 11.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("停止", color = Color(0xFFB91C1C), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        Box(
            Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFFE8ECF2))
                .padding(horizontal = 14.dp, vertical = 11.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("打开主页", color = Color(0xFF1C1C1E), fontSize = 14.sp)
        }
    }
}

private val CompareWallpaper = Color(0xFF2A3D52)

@Composable
internal fun AssistMikaComparisonScene(
    phase: AssistVoicePhase,
    aqaraCaption: String? = null,
    aqaraReply: String? = null,
    mikaStatus: String,
    mikaBody: String?,
) {
    val palette = V3GlassPalette.Night
    MaterialTheme(colorScheme = darkColorScheme()) {
        androidx.compose.runtime.CompositionLocalProvider(LocalV3Glass provides palette) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(CompareWallpaper)
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Aqara", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
                        Spacer(Modifier.height(8.dp))
                        AssistFloatingCard(
                            phase = phase,
                            caption = aqaraCaption,
                            reply = aqaraReply,
                            hintLine = null,
                            onClose = {},
                            onStop = {},
                            onOpenHome = {},
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Mika", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
                        Spacer(Modifier.height(8.dp))
                        MikaCapsuleCardReference(
                            title = "Mika",
                            status = mikaStatus,
                            body = mikaBody,
                        )
                    }
                }
            }
        }
    }
}