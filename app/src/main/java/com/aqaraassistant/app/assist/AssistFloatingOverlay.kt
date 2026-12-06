package com.aqaraassistant.app.assist

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqaraassistant.app.R
import com.aqaraassistant.designsystem.V3Orb
import com.aqaraassistant.designsystem.V3OrbExpression
import com.aqaraassistant.designsystem.V3OrbMode

/** Mika [CapsuleCardContent.CardShape] / [com.wangzan101.mika.capsule.CardWidth]. */
internal val AssistCardCorner = 22.dp
internal val AssistCardStandardWidth = 322.dp
internal val AssistCardSideMargin = 12.dp

/** Matches Mika header logo slot; dynamic orb lives in [AssistOrbBand] below. */
private val AssistHeaderLogoSize = 28.dp
private val AssistOrbDiameter = 72.dp

private val AssistCardFill = Color(0xF015171C)
private val AssistCardBorder = Color(0x40FFFFFF)
private val AssistPrimaryText = Color(0xFFF4F4F5)
private val AssistSecondaryText = Color(0xFFA1A1AA)
private val AssistChipFill = Color(0xFF27272F)

@Composable
fun AssistFloatingOverlay(
    phase: AssistVoicePhase,
    caption: String?,
    reply: String?,
    hintLine: String?,
    onDismissOverlay: () -> Unit,
    onClose: () -> Unit,
    onStop: () -> Unit,
    onOpenHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismissOverlay,
            ),
    ) {
        AssistFloatingCard(
            phase = phase,
            caption = caption,
            reply = reply,
            hintLine = hintLine,
            onClose = onClose,
            onStop = onStop,
            onOpenHome = onOpenHome,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = AssistCardSideMargin, vertical = 14.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { /* consume */ },
        )
    }
}

/** Compact voice card (Mika [CapsuleCardContent] header row + dedicated orb band). */
@Composable
fun AssistFloatingCard(
    phase: AssistVoicePhase,
    caption: String?,
    reply: String?,
    hintLine: String?,
    onClose: () -> Unit,
    onStop: () -> Unit,
    onOpenHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardShape = RoundedCornerShape(AssistCardCorner)
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val cardWidth = minOf(AssistCardStandardWidth, screenWidth - AssistCardSideMargin * 2)
    val orbExpr = remember(phase) {
        when (phase) {
            AssistVoicePhase.Listening -> V3OrbExpression.Listening
            AssistVoicePhase.Processing -> V3OrbExpression.Thinking
            AssistVoicePhase.Speaking -> V3OrbExpression.Speaking
            AssistVoicePhase.Idle -> V3OrbExpression.Idle
        }
    }
    val statusText = when (phase) {
        AssistVoicePhase.Listening -> stringResource(R.string.assist_status_listening)
        AssistVoicePhase.Processing -> stringResource(R.string.assist_status_thinking)
        AssistVoicePhase.Speaking -> stringResource(R.string.assist_status_speaking)
        AssistVoicePhase.Idle -> hintLine?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.assist_status_idle)
    }

    Column(
        modifier = modifier
            .widthIn(min = 240.dp, max = cardWidth)
            .shadow(12.dp, cardShape, clip = false)
            .clip(cardShape)
            .background(AssistCardFill)
            .border(1.dp, AssistCardBorder, cardShape)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        AssistCardHeader(
            title = stringResource(R.string.assist_title),
            status = statusText,
            onClose = onClose,
        )
        Spacer(Modifier.height(8.dp))
        AssistOrbBand(expression = orbExpr, diameter = AssistOrbDiameter)
        Spacer(Modifier.height(10.dp))
        caption?.takeIf { it.isNotBlank() && phase == AssistVoicePhase.Listening }?.let { line ->
            AssistTextChip(line)
            Spacer(Modifier.height(10.dp))
        }
        reply?.takeIf { it.isNotBlank() && phase != AssistVoicePhase.Listening }?.let { line ->
            AssistTextChip(line, maxLines = 5)
            Spacer(Modifier.height(10.dp))
        }
        AssistActionRow(onStop = onStop, onOpenHome = onOpenHome)
    }
}

/** Mika [CapsuleCardContent.Header]: logo column is reserved; orb is not drawn here. */
@Composable
private fun AssistCardHeader(
    title: String,
    status: String,
    onClose: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Spacer(Modifier.size(AssistHeaderLogoSize))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = AssistPrimaryText,
                fontSize = 14.5.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                status,
                color = AssistSecondaryText,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            "✕",
            color = AssistSecondaryText,
            fontSize = 18.sp,
            modifier = Modifier
                .clickable(role = Role.Button, onClick = onClose)
                .padding(horizontal = 4.dp, vertical = 2.dp),
        )
    }
}

/** Dedicated, clipped, horizontally centered orb — no overlap with header or chips. */
@Composable
private fun AssistOrbBand(expression: V3OrbExpression, diameter: Dp) {
    val bandHeight = diameter + 12.dp
    Box(
        Modifier
            .fillMaxWidth()
            .height(bandHeight)
            .clip(RectangleShape)
            .clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        V3Orb(
            mode = V3OrbMode.Animated,
            expression = expression,
            size = diameter,
        )
    }
}

@Composable
private fun AssistActionRow(onStop: () -> Unit, onOpenHome: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0x33EF4444))
                .clickable(role = Role.Button, onClick = onStop)
                .padding(vertical = 11.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                stringResource(R.string.action_stop_speak),
                color = Color(0xFFFCA5A5),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Box(
            Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(AssistChipFill)
                .clickable(role = Role.Button, onClick = onOpenHome)
                .padding(horizontal = 14.dp, vertical = 11.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                stringResource(R.string.action_open_home),
                color = AssistPrimaryText,
                fontSize = 14.sp,
            )
        }
    }
}

@Composable
private fun AssistTextChip(text: String, maxLines: Int = 4) {
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 120.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(AssistChipFill)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            text,
            color = AssistPrimaryText,
            fontSize = 13.5.sp,
            lineHeight = 19.sp,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Start,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}