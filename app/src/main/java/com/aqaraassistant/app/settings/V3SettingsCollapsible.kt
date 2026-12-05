package com.aqaraassistant.app.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqaraassistant.app.R
import com.aqaraassistant.designsystem.LocalV3Glass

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
internal fun CollapsibleSettingsSection(
    sectionKey: String,
    title: String,
    summary: String,
    ready: Boolean,
    state: CollapsibleSectionState,
    content: @Composable () -> Unit,
) {
    val palette = LocalV3Glass.current
    val expanded = state.isExpanded(sectionKey)
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .clickable(role = Role.Button) { state.toggle(sectionKey) }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, color = palette.onGlass, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(summary, color = palette.secondaryText, fontSize = 12.sp)
            }
            Text(
                if (ready) "●" else "○",
                color = if (ready) androidx.compose.ui.graphics.Color(0xFF22C55E)
                else androidx.compose.ui.graphics.Color(0xFFEF4444),
                fontSize = 14.sp,
            )
            Text(if (expanded) "▾" else "▸", color = palette.onGlass, fontSize = 16.sp, modifier = Modifier.padding(start = 8.dp))
        }
        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                content()
            }
        }
    }
}

@Composable
internal fun configuredSummary(ready: Boolean): String =
    if (ready) stringResource(R.string.settings_status_configured)
    else stringResource(R.string.settings_status_not_configured)