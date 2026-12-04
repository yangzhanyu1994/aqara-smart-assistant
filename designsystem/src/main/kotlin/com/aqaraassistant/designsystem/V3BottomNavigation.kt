package com.aqaraassistant.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class V3Destination {
    Home, Assistant, Profile,
}

/**
 * A controlled tab bar. `label` may be supplied from Android string resources.
 * `icon` must be decorative (Icon(contentDescription = null)) because the label names the tab.
 */
@Composable
fun V3BottomNavigation(
    selected: V3Destination,
    onSelect: (V3Destination) -> Unit,
    icon: @Composable (V3Destination) -> Unit,
    modifier: Modifier = Modifier,
    highContrast: Boolean = false,
    label: (V3Destination) -> String = {
        when (it) {
            V3Destination.Home -> "家"
            V3Destination.Assistant -> "AI"
            V3Destination.Profile -> "我的"
        }
    },
) {
    val shape = RoundedCornerShape(topStart = V3Glass.Corner, topEnd = V3Glass.Corner)
    NavigationBar(
        modifier = modifier.v3GlassSurface(shape, highContrast),
        containerColor = Color.Transparent,
        contentColor = V3Glass.OnGlass,
        tonalElevation = 0.dp,
    ) {
        V3Destination.entries.forEach { tab ->
            NavigationBarItem(
                selected = selected == tab,
                onClick = { onSelect(tab) },
                icon = { icon(tab) },
                label = { Text(label(tab)) },
                alwaysShowLabel = true,
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = if (highContrast) Color.Black else V3Glass.OnGlass,
                    selectedTextColor = V3Glass.OnGlass,
                    indicatorColor = if (highContrast) Color.White else Color(0xFF3C5574),
                    unselectedIconColor = V3Glass.OnGlass,
                    unselectedTextColor = V3Glass.OnGlass,
                ),
            )
        }
    }
}
