package com.aqaraassistant.app.home

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Shared dimensions for the home bottom trio: hub entry, voice capsule, and tab bar.
 * Matches [V3FlowVoiceInputBar] compact shell (~54dp).
 */
object V3BottomChrome {
    val BarHeight = 54.dp
    val CornerRadius = 28.dp
    val HorizontalMargin = 22.dp
    /** Gap between the three bottom chrome rows. */
    val BarGap = 8.dp
    val TrailingControlSize = 42.dp
    val VerticalPad = 6.dp
}

fun Modifier.v3BottomChromeHorizontal(): Modifier =
    padding(horizontal = V3BottomChrome.HorizontalMargin)

@Composable
fun Modifier.v3BottomChromeBarShell(
    highContrast: Boolean,
    corner: Dp = V3BottomChrome.CornerRadius,
): Modifier = this
    .height(V3BottomChrome.BarHeight)
    .homeGlass(corner, highContrast)