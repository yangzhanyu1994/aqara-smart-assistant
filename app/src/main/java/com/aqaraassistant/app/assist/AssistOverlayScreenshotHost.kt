package com.aqaraassistant.app.assist

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.aqaraassistant.app.R
import com.aqaraassistant.designsystem.LocalV3Glass
import com.aqaraassistant.designsystem.V3GlassPalette

/** Full handset width for side-by-side compare (each panel is one phone). */
internal val AssistScreenshotPhoneWidthDp = 412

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

/**
 * Two full-width handsets at identical scale: reference photo (left) and Aqara render (right).
 * Parent canvas width should be [AssistScreenshotPhoneWidthDp] * 2.
 */
@Composable
internal fun AssistMikaReferenceCompareScene(
    phase: AssistVoicePhase,
    caption: String? = null,
    reply: String? = null,
) {
    val panelWidth = LocalConfiguration.current.screenWidthDp.dp / 2
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .width(panelWidth)
                .fillMaxHeight()
                .align(Alignment.CenterStart),
        ) {
            Image(
                painter = painterResource(R.drawable.mika_floating_reference),
                contentDescription = "Mika reference",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds,
            )
        }
        Box(
            Modifier
                .width(panelWidth)
                .fillMaxHeight()
                .align(Alignment.CenterEnd)
                .background(HomeWallpaper),
        ) {
            AssistOverlayScreenshotScene(phase, caption, reply)
        }
    }
}