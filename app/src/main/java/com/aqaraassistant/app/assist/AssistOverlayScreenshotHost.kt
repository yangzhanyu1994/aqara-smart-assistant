package com.aqaraassistant.app.assist

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.aqaraassistant.app.R
import com.aqaraassistant.designsystem.LocalV3Glass
import com.aqaraassistant.designsystem.V3GlassPalette

/** Dark wallpaper similar to a typical Samsung home screen behind the float card. */
private val HomeWallpaper = Brush.verticalGradient(
    colors = listOf(
        Color(0xFF0B1220),
        Color(0xFF1A2740),
        Color(0xFF101820),
    ),
)

@Composable
internal fun AssistOverlayScreenshotScene(
    phase: AssistVoicePhase,
    caption: String? = null,
    reply: String? = null,
) {
    CompositionLocalProvider(LocalV3Glass provides V3GlassPalette.Night) {
        Box(
            Modifier
                .fillMaxSize()
                .background(HomeWallpaper),
        ) {
            AssistFloatingOverlay(
                phase = phase,
                caption = caption,
                reply = reply,
                hintLine = null,
                onDismissOverlay = {},
                onClose = {},
                onStop = {},
            )
        }
    }
}

/** Side-by-side: user-provided Mika Samsung reference | Aqara render on the same aspect canvas. */
@Composable
internal fun AssistMikaReferenceCompareScene(
    phase: AssistVoicePhase,
    caption: String? = null,
    reply: String? = null,
) {
    Row(Modifier.fillMaxSize()) {
        Image(
            painter = painterResource(R.drawable.mika_floating_reference),
            contentDescription = "Mika reference",
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            contentScale = ContentScale.Crop,
        )
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .background(HomeWallpaper),
        ) {
            AssistOverlayScreenshotScene(phase, caption, reply)
        }
    }
}