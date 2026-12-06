package com.aqaraassistant.app.assist

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.aqaraassistant.app.R
import com.aqaraassistant.designsystem.LocalV3Glass
import com.aqaraassistant.designsystem.V3GlassPalette

/**
 * Reference handset pixels (Samsung screenshot of Mika Fork).
 * Snapshots use this aspect so the card is compared at the same scale.
 */
internal const val AssistScreenshotPhoneWidthPx = 1080
internal const val AssistScreenshotPhoneHeightPx = 2520

@Composable
internal fun AssistOverlayScreenshotScene(
    phase: AssistVoicePhase,
    caption: String? = null,
    reply: String? = null,
) {
    CompositionLocalProvider(LocalV3Glass provides V3GlassPalette.Night) {
        Box(Modifier.fillMaxSize()) {
            Image(
                painter = painterResource(R.drawable.mika_floating_reference),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds,
            )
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
 * Left: the Mika photo at its own aspect, uncropped.
 * Right: the same photo as the home wallpaper, with the Aqara card on top.
 * Parent width must be [AssistScreenshotPhoneWidthPx] * 2 and height
 * [AssistScreenshotPhoneHeightPx], so both panels share one scale.
 */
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
            contentScale = ContentScale.FillBounds,
        )
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight(),
        ) {
            AssistOverlayScreenshotScene(phase, caption, reply)
        }
    }
}
