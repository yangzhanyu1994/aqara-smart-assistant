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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.aqaraassistant.designsystem.LocalV3Glass
import com.aqaraassistant.designsystem.V3Orb
import com.aqaraassistant.designsystem.V3OrbExpression
import com.aqaraassistant.designsystem.V3OrbMode

@Composable
fun AssistFloatingOverlay(
    voiceActive: Boolean,
    statusLine: String?,
    transcriptLine: String?,
    primaryLabel: String,
    onDismissOverlay: () -> Unit,
    onClose: () -> Unit,
    onPrimaryAction: () -> Unit,
    onOpenHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalV3Glass.current
    val cardShape = RoundedCornerShape(28.dp)
    val assistExpr = remember(voiceActive, statusLine, transcriptLine) {
        resolveAssistOrbExpression(voiceActive, statusLine, transcriptLine)
    }
    val displayStatus = assistStatusText(voiceActive, statusLine, transcriptLine)
    val transcriptBody = assistTranscriptBody(voiceActive, statusLine, transcriptLine)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.38f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismissOverlay,
            )
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 24.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .clip(cardShape)
                .background(palette.cardFill)
                .border(1.dp, palette.cardBorder, cardShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { /* consume */ }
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
                    color = palette.onGlass,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "✕",
                    color = palette.secondaryText,
                    fontSize = 20.sp,
                    modifier = Modifier
                        .clickable(role = Role.Button, onClick = onClose)
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 96.dp),
                contentAlignment = Alignment.Center,
            ) {
                V3Orb(
                    mode = V3OrbMode.Animated,
                    expression = assistExpr,
                    modifier = Modifier.size(88.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                displayStatus,
                color = palette.onGlass,
                fontSize = 15.sp,
                lineHeight = 22.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            transcriptBody?.takeIf { it.isNotBlank() }?.let { line ->
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.chipFill)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(
                        line.trimAssistMicPrefix(),
                        color = palette.onGlass,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (voiceActive) Color(0x33EF4444) else palette.chipSelectedFill)
                        .clickable(role = Role.Button, onClick = onPrimaryAction)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        primaryLabel,
                        color = if (voiceActive) Color(0xFFFCA5A5) else palette.chipSelectedText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(palette.chipFill)
                        .clickable(role = Role.Button, onClick = onOpenHome)
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(R.string.action_open_home),
                        color = palette.onGlass,
                        fontSize = 14.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun assistStatusText(
    voiceActive: Boolean,
    statusLine: String?,
    transcriptLine: String?,
): String {
    val raw = statusLine.orEmpty()
    val transcript = transcriptLine?.trim().orEmpty().trimAssistMicPrefix()
    return when {
        raw.contains("处理") || raw.contains("执行") || raw.contains("✦") ->
            stringResource(R.string.assist_status_thinking)
        raw.contains("回复") || raw.contains("🔊") ->
            stringResource(R.string.assist_status_speaking)
        voiceActive && transcript.isNotBlank() -> transcript
        voiceActive || raw.contains("听") ->
            stringResource(R.string.assist_status_listening)
        raw.contains("失败") || raw.contains("未完成") || raw.contains("请先") -> raw
        else -> stringResource(R.string.assist_status_idle)
    }
}

@Composable
private fun assistTranscriptBody(
    voiceActive: Boolean,
    statusLine: String?,
    transcriptLine: String?,
): String? {
    val raw = statusLine.orEmpty()
    val transcript = transcriptLine?.trim().orEmpty().trimAssistMicPrefix()
    return when {
        raw.contains("回复") || raw.contains("🔊") -> transcript.takeIf { it.isNotBlank() }
        raw.contains("处理") || raw.contains("执行") || raw.contains("✦") -> null
        voiceActive && transcript.isNotBlank() -> null
        else -> transcript.takeIf { it.isNotBlank() }
    }
}

private fun String.trimAssistMicPrefix(): String =
    removePrefix("🎙 ").removePrefix("🎙").trimStart()

private fun resolveAssistOrbExpression(
    voiceActive: Boolean,
    statusLine: String?,
    transcriptLine: String?,
): V3OrbExpression {
    val raw = statusLine.orEmpty()
    return when {
        raw.contains("失败") || raw.contains("未完成") || raw.contains("请先") ->
            V3OrbExpression.Error
        raw.contains("处理") || raw.contains("执行") || raw.contains("✦") ->
            V3OrbExpression.Thinking
        raw.contains("回复") || raw.contains("🔊") || raw.contains("我在") ->
            V3OrbExpression.Speaking
        voiceActive -> V3OrbExpression.Listening
        else -> V3OrbExpression.Idle
    }
}