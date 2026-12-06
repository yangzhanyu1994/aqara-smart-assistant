package com.aqaraassistant.app.assist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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