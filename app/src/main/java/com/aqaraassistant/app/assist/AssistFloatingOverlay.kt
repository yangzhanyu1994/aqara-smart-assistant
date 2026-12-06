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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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

private val AssistScrim = Color(0xD9000000)
private val AssistCardFill = Color(0xEB141820)
private val AssistCardBorder = Color(0x66FFFFFF)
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
    val cardShape = RoundedCornerShape(28.dp)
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AssistScrim)
            .statusBarsPadding()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismissOverlay,
            ),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 28.dp)
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .clip(cardShape)
                .background(AssistCardFill)
                .border(1.dp, AssistCardBorder, cardShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { /* consume */ }
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.assist_title),
                    color = AssistPrimaryText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "✕",
                    color = AssistSecondaryText,
                    fontSize = 22.sp,
                    modifier = Modifier
                        .clickable(role = Role.Button, onClick = onClose)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .heightIn(max = 200.dp),
                contentAlignment = Alignment.Center,
            ) {
                V3Orb(
                    mode = V3OrbMode.Animated,
                    expression = orbExpr,
                    modifier = Modifier
                        .fillMaxSize(0.62f)
                        .aspectRatio(1f),
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                statusText,
                color = AssistPrimaryText,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            caption?.takeIf { it.isNotBlank() && phase == AssistVoicePhase.Listening }?.let { line ->
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(AssistChipFill)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Text(
                        line,
                        color = AssistPrimaryText,
                        fontSize = 15.sp,
                        lineHeight = 21.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            reply?.takeIf { it.isNotBlank() && phase != AssistVoicePhase.Listening }?.let { line ->
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(AssistChipFill)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Text(
                        line,
                        color = AssistPrimaryText,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0x33EF4444))
                        .clickable(role = Role.Button, onClick = onStop)
                        .padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(R.string.action_stop_speak),
                        color = Color(0xFFFCA5A5),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(AssistChipFill)
                        .clickable(role = Role.Button, onClick = onOpenHome)
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(R.string.action_open_home),
                        color = AssistPrimaryText,
                        fontSize = 15.sp,
                    )
                }
            }
        }
    }
}