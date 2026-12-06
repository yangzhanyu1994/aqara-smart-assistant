package com.aqaraassistant.app.assist

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqaraassistant.designsystem.LocalV3Glass
import com.aqaraassistant.designsystem.V3GlassPalette

/** Fake home wallpaper so transparent margins are visible in Paparazzi shots. */
private val FakeWallpaper = Color(0xFF2A3D52)

@Composable
internal fun AssistOverlayScreenshotScene(
    phase: AssistVoicePhase,
    caption: String? = null,
    reply: String? = null,
) {
    val palette = V3GlassPalette.Night
    MaterialTheme(colorScheme = darkColorScheme()) {
        androidx.compose.runtime.CompositionLocalProvider(LocalV3Glass provides palette) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(FakeWallpaper),
            ) {
                AssistFloatingOverlay(
                    phase = phase,
                    caption = caption,
                    reply = reply,
                    hintLine = null,
                    onDismissOverlay = {},
                    onClose = {},
                    onStop = {},
                    onOpenHome = {},
                )
            }
        }
    }
}

/**
 * Visual reference column aligned to Mika capsule card / voice panel metrics (not shipped UI).
 * See Mika `CapsuleCardContent.kt` (CardShape 22.dp, CardWidth 322.dp) and `CapsuleVoice.kt` (PanelShape 24.dp).
 */
@Composable
internal fun MikaCapsuleReferenceColumn(
    phaseLabel: String,
    subtitle: String,
    body: String?,
) {
    val cardShape = RoundedCornerShape(AssistCardCorner)
    val fill = Color(0xF0F2F4F8)
    val ink = Color(0xFF1C1C1E)
    val sub = Color(0xFF6B7280)
    Column(
        Modifier
            .widthIn(max = AssistCardStandardWidth)
            .clip(cardShape)
            .background(fill)
            .border(1.dp, Color(0x33000000), cardShape)
            .padding(14.dp),
    ) {
        Text("Mika", fontSize = 11.sp, color = sub, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF111827)),
            )
            Column(Modifier.weight(1f)) {
                Text("Mika", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1)
                Text(phaseLabel, fontSize = 12.sp, color = sub, maxLines = 1)
            }
        }
        body?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, fontSize = 13.5.sp, lineHeight = 19.sp, color = ink, maxLines = 4)
        }
        Spacer(Modifier.height(8.dp))
        Text(subtitle, fontSize = 11.sp, color = sub)
    }
}

@Composable
internal fun AssistMikaComparisonScene(
    phase: AssistVoicePhase,
    mikaPhaseLabel: String,
    mikaSubtitle: String,
    caption: String? = null,
    reply: String? = null,
    mikaBody: String? = null,
) {
    val palette = V3GlassPalette.Night
    MaterialTheme(colorScheme = darkColorScheme()) {
        androidx.compose.runtime.CompositionLocalProvider(LocalV3Glass provides palette) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(FakeWallpaper)
                    .padding(16.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Aqara 1.0.10", color = Color.White, fontSize = 11.sp)
                        Spacer(Modifier.height(8.dp))
                        AssistFloatingCard(
                            phase = phase,
                            caption = caption,
                            reply = reply,
                            hintLine = null,
                            onClose = {},
                            onStop = {},
                            onOpenHome = {},
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Mika 参考", color = Color.White, fontSize = 11.sp)
                        Spacer(Modifier.height(8.dp))
                        MikaCapsuleReferenceColumn(mikaPhaseLabel, mikaSubtitle, mikaBody)
                    }
                }
            }
        }
    }
}