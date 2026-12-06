package com.aqaraassistant.app.assist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqaraassistant.app.R
import com.aqaraassistant.designsystem.V3Orb
import com.aqaraassistant.designsystem.V3OrbExpression
import com.aqaraassistant.designsystem.V3OrbMode

internal val AssistCardSideMargin = 16.dp
private val AssistCardCorner = 28.dp
private const val AssistCardHeightShare = 0.26f
private val AssistOrbDiameter = 44.dp

private val AssistCardFill = Color(0xFFFAFAFA)
private val AssistMikaBlue = Color(0xFF1677FF)
private val AssistTitle = Color(0xFF262626)
private val AssistPillFill = Color(0xFFF0F0F0)
private val AssistPillHint = Color(0xFFBFBFBF)
private val AssistSendCircle = Color(0xFFE8E8E8)
private val AssistIconMuted = Color(0xFF595959)

@Composable
fun AssistFloatingOverlay(
    phase: AssistVoicePhase,
    caption: String?,
    reply: String?,
    hintLine: String?,
    onDismissOverlay: () -> Unit,
    onClose: () -> Unit,
    onStop: () -> Unit,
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
        MaterialTheme(colorScheme = lightColorScheme()) {
            AssistFloatingCard(
                phase = phase,
                caption = caption,
                reply = reply,
                hintLine = hintLine,
                onClose = onClose,
                onHangUp = onStop,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = AssistCardSideMargin, vertical = 8.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { /* consume */ },
            )
        }
    }
}

@Composable
fun AssistFloatingCard(
    phase: AssistVoicePhase,
    caption: String?,
    reply: String?,
    hintLine: String?,
    onClose: () -> Unit,
    onHangUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardShape = RoundedCornerShape(AssistCardCorner)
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
    val pillText = when (phase) {
        AssistVoicePhase.Listening -> caption?.takeIf { it.isNotBlank() }
        AssistVoicePhase.Processing, AssistVoicePhase.Speaking -> reply?.takeIf { it.isNotBlank() }
        AssistVoicePhase.Idle -> null
    }

    BoxWithConstraints(modifier) {
        val cardHeight = maxHeight * AssistCardHeightShare
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 220.dp, max = cardHeight.coerceAtLeast(220.dp))
                .shadow(6.dp, cardShape, clip = false, ambientColor = Color.Black.copy(0.12f))
                .clip(cardShape)
                .background(AssistCardFill)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            AssistTopControlsRow(onHangUp = onHangUp, onClose = onClose)
            AssistOrbBand(expression = orbExpr)
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.assist_title),
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                color = AssistTitle,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                statusText,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                color = AssistMikaBlue,
                fontSize = 13.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.assist_mode_auto),
                color = AssistMikaBlue,
                fontSize = 13.sp,
                modifier = Modifier.padding(start = 4.dp),
            )
            Spacer(Modifier.weight(1f))
            AssistMessagePillRow(
                text = pillText,
                showCheck = phase == AssistVoicePhase.Listening && !pillText.isNullOrBlank(),
            )
        }
    }
}

@Composable
private fun AssistTopControlsRow(onHangUp: () -> Unit, onClose: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(36.dp)) {
        Row(
            Modifier.align(Alignment.CenterEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.assist_action_hang_up),
                color = AssistMikaBlue,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clickable(role = Role.Button, onClick = onHangUp)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
            )
            IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.assist_action_close), tint = AssistIconMuted)
            }
        }
    }
}

@Composable
private fun AssistOrbBand(expression: V3OrbExpression) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(AssistOrbDiameter + 8.dp)
            .clip(RectangleShape)
            .clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        V3Orb(
            mode = V3OrbMode.Animated,
            expression = expression,
            size = AssistOrbDiameter,
        )
    }
}

@Composable
private fun AssistMessagePillRow(text: String?, showCheck: Boolean) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier
                .weight(1f)
                .height(44.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(AssistPillFill)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(22.dp), tint = AssistIconMuted)
            Icon(Icons.Outlined.Image, null, Modifier.size(22.dp), tint = AssistIconMuted)
            Text(
                text ?: stringResource(R.string.assist_message_placeholder),
                modifier = Modifier.weight(1f),
                color = if (text.isNullOrBlank()) AssistPillHint else AssistTitle,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (showCheck) {
                Icon(Icons.Filled.Check, null, Modifier.size(22.dp), tint = AssistMikaBlue)
            }
        }
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(AssistSendCircle),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.AutoMirrored.Outlined.Send,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = AssistIconMuted,
            )
        }
    }
}