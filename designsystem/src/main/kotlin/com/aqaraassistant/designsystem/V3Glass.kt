package com.aqaraassistant.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** V3 smoke-glass tokens. These values do not sample or blur background pixels. */
object V3Glass {
    val Fill = Color.White.copy(alpha = 0.13f)
    val Border = Color.White.copy(alpha = 0.31f)
    val Shadow = Color.Black.copy(alpha = 0.19f)
    val RoomScrim = Color(0xFF10151B).copy(alpha = 0.33f)
    val ContrastFill = Color(0xFF202832)
    val OnGlass = Color.White
    val Corner = 20.dp
    val BorderWidth = 1.dp
}

@Immutable
data class V3GlassPalette(
    val isDark: Boolean,
    val baseBg: Color,
    val roomScrim: Color,
    val cardFill: Color,
    val cardBorder: Color,
    val shadow: Color,
    val onGlass: Color,
    val secondaryText: Color,
    val chipFill: Color,
    val chipSelectedFill: Color,
    val chipSelectedText: Color,
    val userBubble: Color,
    val assistantBubble: Color,
    val toolBubble: Color,
    val toolText: Color,
    val dimCardFill: Color,
    val dimCardBorder: Color,
    val dimTitle: Color,
    val dimSub: Color,
) {
    companion object {
        val Night = V3GlassPalette(
            isDark = true,
            baseBg = Color(0xFF10151B),
            roomScrim = Color(0xFF10151B).copy(alpha = 0.44f),
            cardFill = Color.White.copy(alpha = 0.13f),
            cardBorder = Color.White.copy(alpha = 0.28f),
            shadow = Color.Black.copy(alpha = 0.22f),
            onGlass = Color.White,
            secondaryText = Color(0xFFD4E0E7),
            chipFill = Color(0x54171C24),
            chipSelectedFill = Color(0xFFF7F8FA),
            chipSelectedText = Color(0xFF20252A),
            userBubble = Color(0xCC2C4966),
            assistantBubble = Color(0x78151C24),
            toolBubble = Color(0x661F3A3A),
            toolText = Color(0xFFA8F0D8),
            dimCardFill = Color(0x6612171E),
            dimCardBorder = Color(0x33FFFFFF),
            dimTitle = Color(0xFFD3DCE2),
            dimSub = Color(0xFF93A3AE),
        )

        val Day = V3GlassPalette(
            isDark = false,
            baseBg = Color(0xFFE9F0F6),
            roomScrim = Color(0xFFF2F6FA).copy(alpha = 0.56f),
            cardFill = Color(0xCCFFFFFF),
            cardBorder = Color(0xF0FFFFFF),
            shadow = Color(0x221A2A3A),
            onGlass = Color(0xFF1A222B),
            secondaryText = Color(0xFF4A5A6A),
            chipFill = Color(0x99FFFFFF),
            chipSelectedFill = Color(0xFF1E2936),
            chipSelectedText = Color.White,
            userBubble = Color(0xFF2563EB),
            assistantBubble = Color(0xDEFFFFFF),
            toolBubble = Color(0xFFDDF5EC),
            toolText = Color(0xFF0E6B4C),
            dimCardFill = Color(0xA6E4EBF2),
            dimCardBorder = Color(0xCCFFFFFF),
            dimTitle = Color(0xFF3A4754),
            dimSub = Color(0xFF637383),
        )
    }
}

val LocalV3Glass = staticCompositionLocalOf { V3GlassPalette.Night }

internal fun Modifier.v3GlassSurface(
    shape: RoundedCornerShape,
    highContrast: Boolean,
): Modifier = this
    .clip(shape)
    .background(
        brush = Brush.verticalGradient(
            if (highContrast) {
                listOf(V3Glass.ContrastFill, V3Glass.ContrastFill)
            } else {
                listOf(V3Glass.Fill, Color.White.copy(alpha = 0.08f))
            },
        ),
        shape = shape,
    )
    .border(
        V3Glass.BorderWidth,
        if (highContrast) Color.White else V3Glass.Border,
        shape,
    )

/** Place atop a scrimmed room image or solid background. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    highContrast: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val palette = LocalV3Glass.current
    val shape = RoundedCornerShape(V3Glass.Corner)
    Box(
        modifier = modifier
            .shadow(
                elevation = 6.dp,
                shape = shape,
                ambientColor = palette.shadow,
                spotColor = palette.shadow,
            )
            .clip(shape)
            .background(if (highContrast) V3Glass.ContrastFill else palette.cardFill)
            .border(V3Glass.BorderWidth, if (highContrast) Color.White else palette.cardBorder, shape)
            .padding(16.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides palette.onGlass) {
            content()
        }
    }
}
