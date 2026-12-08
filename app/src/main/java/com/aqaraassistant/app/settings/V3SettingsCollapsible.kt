package com.aqaraassistant.app.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqaraassistant.app.R
import com.aqaraassistant.designsystem.LocalV3Glass
import com.aqaraassistant.designsystem.V3Glass

internal class CollapsibleSectionState {
    private val expanded = mutableStateMapOf<String, Boolean>()

    fun isExpanded(key: String): Boolean = expanded[key] == true

    fun toggle(key: String) {
        expanded[key] = !isExpanded(key)
    }
}

@Composable
internal fun rememberCollapsibleSectionState(): CollapsibleSectionState = remember { CollapsibleSectionState() }

@Composable
internal fun Modifier.settingsGlass(corner: Dp, clipContent: Boolean = true): Modifier {
    val palette = LocalV3Glass.current
    val shape = RoundedCornerShape(corner)
    val clipped = if (clipContent) Modifier.clip(shape) else Modifier
    // clip() also clips pointer input. An expanding section keeps a stale clip
    // over the header, so taps on the revealed rows never reach their clickables.
    return shadow(6.dp, shape, ambientColor = palette.shadow, spotColor = palette.shadow)
        .then(clipped)
        .background(palette.cardFill, shape)
        .border(V3Glass.BorderWidth, palette.cardBorder, shape)
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun CollapsibleSettingsSection(
    sectionKey: String,
    title: String,
    summary: String,
    ready: Boolean,
    state: CollapsibleSectionState,
    animated: Boolean = true,
    content: @Composable () -> Unit,
) {
    val palette = LocalV3Glass.current
    val expanded = state.isExpanded(sectionKey)
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "settings_section_chevron",
    )
    Column(
        Modifier
            .fillMaxWidth()
            .semantics { testTagsAsResourceId = true }
            .settingsGlass(18.dp, clipContent = false),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .testTag("settings_section_$sectionKey")
                .clickable(role = Role.Button) { state.toggle(sectionKey) }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (ready) Color(0xFF22C55E) else Color(0xFFEF4444)),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = palette.onGlass, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(summary, color = palette.secondaryText, fontSize = 12.sp, lineHeight = 16.sp)
            }
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = palette.onGlass,
                modifier = Modifier
                    .size(24.dp)
                    .graphicsLayer { rotationZ = chevronRotation },
            )
        }
        val body: @Composable () -> Unit = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                content()
            }
        }
        if (animated) {
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(),
                exit = shrinkVertically(),
            ) {
                body()
            }
        } else if (expanded) {
            body()
        }
    }
}

@Composable
internal fun configuredSummary(ready: Boolean): String =
    if (ready) stringResource(R.string.settings_status_configured)
    else stringResource(R.string.settings_status_not_configured)