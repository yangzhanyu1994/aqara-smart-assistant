package com.aqaraassistant.app.assist

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqaraassistant.app.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** Side inset from [com.wangzan101.mika.assistant.AssistantOverlay] (16.dp). */
internal val AssistCardSideMargin = 16.dp

/**
 * Gap from the card to the screen bottom when the nav inset is zero.
 * On device, [navigationBarsPadding] sits this above the nav bar.
 * The Mika Fork photo measures ~26dp from card to the physical bottom.
 */
internal val AssistCardBottomMargin = 24.dp

private val AssistCardCorner = 28.dp
private val AssistOrbDiameter = 48.dp
private val AssistPillHeight = 48.dp
private val AssistSendDiameter = 36.dp

private val AssistAccent = Color(0xFF0A7CFF)
private val AssistInk = Color(0xFF1C1C1E)
private val AssistInk2 = Color(0xFF5F6068)
private val AssistInk3 = Color(0xFF9A9BA3)
private val AssistAnswer = Color(0xFF1C1C1E)
private val AssistCardFill = Color.White
private val AssistPillFill = Color(0xFFF0F0F2)
private val AssistSendFill = Color(0xFFE4E4E8)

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
    modelBadge: String? = null,
    toolStatus: String? = null,
    canAbort: Boolean = false,
    onAbortTask: () -> Unit = {},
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
                modelBadge = modelBadge,
                toolStatus = toolStatus,
                canAbort = canAbort,
                onAbortTask = onAbortTask,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = AssistCardSideMargin)
                    .padding(bottom = AssistCardBottomMargin)
                    .widthIn(max = 540.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { /* consume taps on the card */ },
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
    modelBadge: String? = null,
    toolStatus: String? = null,
    canAbort: Boolean = false,
    onAbortTask: () -> Unit = {},
) {
    val statusText = when (phase) {
        AssistVoicePhase.Listening -> stringResource(R.string.assist_status_listening)
        AssistVoicePhase.Processing -> stringResource(R.string.assist_status_thinking)
        AssistVoicePhase.Speaking -> stringResource(R.string.assist_status_speaking)
        AssistVoicePhase.Idle -> hintLine?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.assist_status_idle)
    }
    val answerAboveBar = when (phase) {
        AssistVoicePhase.Listening -> caption?.takeIf { it.isNotBlank() }
        AssistVoicePhase.Processing, AssistVoicePhase.Speaking -> reply?.takeIf { it.isNotBlank() }
        AssistVoicePhase.Idle -> null
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AssistCardCorner),
        color = AssistCardFill,
        contentColor = AssistInk,
        shadowElevation = 10.dp,
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Box(Modifier.fillMaxWidth()) {
                Column(
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 48.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    AssistDottedSphere(phase = phase, diameter = AssistOrbDiameter)
                    Text(
                        stringResource(R.string.assist_title),
                        color = AssistInk,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        statusText,
                        color = AssistAccent,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    Modifier.align(Alignment.TopEnd),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.assist_action_hang_up),
                        color = AssistAccent,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clickable(role = Role.Button, onClick = onHangUp)
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                    )
                    IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.assist_action_close),
                            tint = AssistInk2,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (modelBadge != null || toolStatus != null || canAbort) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        toolStatus?.takeIf { it.isNotBlank() } ?: modelBadge.orEmpty(),
                        color = AssistAccent,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (canAbort) {
                        Text(
                            "中止任务",
                            color = Color(0xFFD93025),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clickable(role = Role.Button, onClick = onAbortTask)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            } else {
                Text(
                    stringResource(R.string.assist_mode_auto),
                    color = AssistAccent,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 2.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            if (answerAboveBar != null) {
                Text(
                    answerAboveBar,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    color = AssistAnswer,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
            }
            AssistMessagePill()
        }
    }
}

/**
 * Lat/lon dotted sphere. Scale and pulse are uniform, so listening / thinking /
 * speaking change spin only and the outline stays a circle. Speaking used to
 * map to the ribbon preset, which draws a flattened band.
 */
@Composable
private fun AssistDottedSphere(phase: AssistVoicePhase, diameter: Dp) {
    var seconds by remember { mutableFloatStateOf(0.85f) }
    LaunchedEffect(Unit) {
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            seconds += (now - last) / 1_000_000_000f
            last = now
        }
    }
    val accent = AssistAccent
    Canvas(Modifier.size(diameter)) {
        val s = size.minDimension
        val cx = s / 2f
        val cy = s / 2f
        val spin = when (phase) {
            AssistVoicePhase.Listening -> 0.28f
            AssistVoicePhase.Processing -> 0.65f
            AssistVoicePhase.Speaking -> 0.42f
            AssistVoicePhase.Idle -> 0.12f
        }
        val pulse = when (phase) {
            AssistVoicePhase.Listening -> 0.03f * sin(seconds * 2.2f)
            AssistVoicePhase.Speaking -> 0.04f * sin(seconds * 2.5f)
            AssistVoicePhase.Processing -> 0.02f * sin(seconds * 1.6f)
            AssistVoicePhase.Idle -> 0.015f * sin(seconds * 1.1f)
        }
        val radius = s * 0.42f * (1f + pulse)
        val yaw = seconds * spin
        val tilt = 0.42f
        val st = sin(tilt)
        val ct = cos(tilt)
        val sy = sin(yaw)
        val cyw = cos(yaw)
        val latRings = 8
        val lonDensity = 20f
        for (li in 0..latRings) {
            val lat = -PI.toFloat() / 2f + (li.toFloat() / latRings) * PI.toFloat()
            val cosLat = cos(lat)
            val sinLat = sin(lat)
            val lonCount = max(1, (abs(cosLat) * lonDensity).roundToInt())
            for (lj in 0 until lonCount) {
                val lon = (lj.toFloat() / lonCount) * 2f * PI.toFloat()
                val x = cosLat * cos(lon)
                val y = sinLat
                val z = cosLat * sin(lon)
                val x1 = x * cyw + z * sy
                val z1 = -x * sy + z * cyw
                val y1 = y * ct - z1 * st
                val z2 = y * st + z1 * ct
                val depth = ((z2 + 1f) / 2f).coerceIn(0f, 1f)
                if (depth < 0.12f) continue
                drawCircle(
                    color = accent,
                    radius = 1.7f + 2.3f * depth,
                    center = Offset(cx + x1 * radius, cy - y1 * radius),
                    alpha = (0.20f + 0.80f * depth).coerceIn(0.08f, 1f),
                )
            }
        }
    }
}

@Composable
private fun AssistMessagePill() {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 6.dp)
            .height(AssistPillHeight)
            .clip(RoundedCornerShape(24.dp))
            .background(AssistPillFill)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Outlined.PhotoCamera, contentDescription = null, Modifier.size(22.dp), tint = AssistInk)
        Icon(Icons.Outlined.Image, contentDescription = null, Modifier.size(22.dp), tint = AssistInk)
        Text(
            stringResource(R.string.assist_message_placeholder),
            modifier = Modifier.weight(1f),
            color = AssistInk3,
            fontSize = 16.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(Icons.Outlined.Check, contentDescription = null, Modifier.size(22.dp), tint = AssistAccent)
        Box(
            Modifier
                .size(AssistSendDiameter)
                .clip(CircleShape)
                .background(AssistSendFill),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.ArrowUpward,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = AssistInk2,
            )
        }
    }
}
