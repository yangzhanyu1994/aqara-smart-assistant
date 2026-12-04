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

/** Place atop a dark, scrimmed room image or solid background. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    highContrast: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(V3Glass.Corner)
    Box(
        modifier = modifier
            .shadow(
                elevation = 6.dp,
                shape = shape,
                ambientColor = V3Glass.Shadow,
                spotColor = V3Glass.Shadow,
            )
            .v3GlassSurface(shape, highContrast)
            .padding(16.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides V3Glass.OnGlass) {
            content()
        }
    }
}
