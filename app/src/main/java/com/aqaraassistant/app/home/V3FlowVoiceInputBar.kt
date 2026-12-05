package com.aqaraassistant.app.home

import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.aqaraassistant.app.R
import com.aqaraassistant.app.assistant.V3AssistantMode
import com.aqaraassistant.designsystem.LocalV3Glass
import com.aqaraassistant.designsystem.V3Glass
import com.aqaraassistant.designsystem.V3Orb
import com.aqaraassistant.designsystem.V3OrbExpression
import com.aqaraassistant.designsystem.V3OrbMode
import kotlinx.coroutines.withTimeoutOrNull

/** Trailing phone/orb control — row height anchor for home + chat bars. */
private val FlowBarTrailingSize = 42.dp
/** Vertical inset inside the aurora shell (≈6dp × 2 + 42dp ≈ 54dp compact). */
private val FlowBarVerticalPad = 6.dp
private val FlowBarCompactMinHeight = FlowBarTrailingSize + FlowBarVerticalPad * 2
private val FlowBarCapsuleRadius = 28.dp

/** Home bottom bar: show work orb only while inline assist is active. */
fun homeFlowTrailingOrb(active: Boolean, statusLine: String?): V3OrbExpression? {
    if (!active) return null
    val s = statusLine.orEmpty()
    return when {
        s.contains("处理") || s.contains("执行") || s.contains("✦") -> V3OrbExpression.Thinking
        s.contains("回复") || s.contains("🔊") -> V3OrbExpression.Speaking
        else -> V3OrbExpression.Listening
    }
}

/** Chat bottom bar: idle shows phone; work states show animated orb in the trailing slot. */
fun assistantFlowTrailingOrb(mode: V3AssistantMode, holdActive: Boolean): V3OrbExpression? {
    if (holdActive) return V3OrbExpression.Listening
    return when (mode) {
        V3AssistantMode.Processing -> V3OrbExpression.Thinking
        V3AssistantMode.Speaking -> V3OrbExpression.Speaking
        V3AssistantMode.Listening -> V3OrbExpression.Listening
        V3AssistantMode.Error -> V3OrbExpression.Error
        V3AssistantMode.Idle -> null
    }
}

/**
 * Shared aurora glass bottom input bar for Home and AI chat.
 * Short tap / long-press gestures are handled on the bar shell; [centerContent] fills the middle.
 */
@Composable
fun V3FlowVoiceInputBar(
    highContrast: Boolean,
    active: Boolean,
    onBarShortTap: () -> Unit,
    onLongPressStart: () -> Unit,
    onLongPressRelease: () -> Unit,
    trailingOrbExpression: V3OrbExpression?,
    onPhoneClick: () -> Unit,
    modifier: Modifier = Modifier,
    phoneEnabled: Boolean = true,
    barContentDescription: String = stringResource(R.string.flow_input_bar_semantics),
    alternateTrailing: (@Composable () -> Unit)? = null,
    centerContent: @Composable RowScope.() -> Unit,
) {
    val palette = LocalV3Glass.current
    val latestShortTap by rememberUpdatedState(onBarShortTap)
    val latestHoldStart by rememberUpdatedState(onLongPressStart)
    val latestHoldRelease by rememberUpdatedState(onLongPressRelease)
    val angleState = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var lastNanos = withFrameNanos { it }
        var currentSpeed = 42f
        while (true) {
            withFrameNanos { now ->
                val dt = ((now - lastNanos).coerceIn(0L, 64_000_000L)) / 1_000_000_000f
                lastNanos = now
                val targetSpeed = if (active) 280f else 42f
                currentSpeed += (targetSpeed - currentSpeed) * (dt * 6f).coerceAtMost(1f)
                angleState.floatValue = (angleState.floatValue + currentSpeed * dt) % 360f
            }
        }
    }
    val shape = RoundedCornerShape(FlowBarCapsuleRadius)
    val auroraColorInts = remember {
        intArrayOf(
            0xFF4285F4.toInt(),
            0xFF7B61FF.toInt(),
            0xFFE066A6.toInt(),
            0xFF38BDF8.toInt(),
            0xFF34D399.toInt(),
            0xFF4285F4.toInt(),
        )
    }
    val shaderMatrix = remember { android.graphics.Matrix() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = FlowBarCompactMinHeight)
            .shadow(if (active) 12.dp else 6.dp, shape, ambientColor = Color(0x554285F4), spotColor = Color(0x669B72CB))
            .clip(shape)
            .background(if (highContrast) V3Glass.ContrastFill else palette.cardFill)
            .drawWithContent {
                drawContent()
                val cornerPx = minOf(size.height / 2f, FlowBarCapsuleRadius.toPx())
                val strokePx = (if (active) 2.8.dp else 1.6.dp).toPx()
                val glowPx = (if (active) 6.5.dp else 3.5.dp).toPx()
                val shader = android.graphics.SweepGradient(center.x, center.y, auroraColorInts, null)
                shaderMatrix.setRotate(angleState.floatValue, center.x, center.y)
                shader.setLocalMatrix(shaderMatrix)
                val brush = ShaderBrush(shader)
                val glowInset = glowPx / 2f
                drawRoundRect(
                    brush = brush,
                    topLeft = Offset(glowInset, glowInset),
                    size = Size(size.width - glowPx, size.height - glowPx),
                    cornerRadius = CornerRadius((cornerPx - glowInset).coerceAtLeast(0f)),
                    style = Stroke(width = glowPx),
                    alpha = if (active) 0.34f else 0.18f,
                )
                val inset = strokePx / 2f
                drawRoundRect(
                    brush = brush,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - strokePx, size.height - strokePx),
                    cornerRadius = CornerRadius((cornerPx - inset).coerceAtLeast(0f)),
                    style = Stroke(width = strokePx),
                    alpha = if (active) 0.98f else 0.80f,
                )
            }
            .semantics { contentDescription = barContentDescription }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val upEarly = withTimeoutOrNull(320L) {
                        waitForUpOrCancellation(PointerEventPass.Initial)
                    }
                    if (upEarly == null) {
                        latestHoldStart()
                        waitForUpOrCancellation(PointerEventPass.Initial)
                        latestHoldRelease()
                    } else {
                        latestShortTap()
                    }
                }
            }
            .padding(start = 14.dp, end = 8.dp, top = FlowBarVerticalPad, bottom = FlowBarVerticalPad),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = FlowBarTrailingSize),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            centerContent()
            alternateTrailing?.invoke()
            if (alternateTrailing == null) {
                FlowInputPhoneOrOrbSlot(
                    orbExpression = trailingOrbExpression,
                    phoneEnabled = phoneEnabled,
                    onPhoneClick = onPhoneClick,
                )
            }
        }
    }
}

/** Leading ✦ marker shared by home and chat idle bars (no background layer). */
@Composable
fun FlowVoiceInputLeadingStar(active: Boolean) {
    Text(
        "✦",
        fontSize = 17.sp,
        lineHeight = 20.sp,
        color = if (active) Color(0xFF4EEBFF) else Color(0xFF60A5FA),
    )
}

/**
 * Home / hold-to-talk idle hint in the bar center. Uses a plain [Box], not Material [TextField],
 * so no DecorationBox surface strip appears under the hint on device.
 */
@Composable
fun RowScope.FlowVoiceInputIdleHint(
    hint: String,
    hintColor: Color,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleColor: Color = Color(0xFF38BDF8),
) {
    Box(
        modifier.weight(1f).then(modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (subtitle.isNullOrBlank()) {
            Text(
                hint,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = hintColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    subtitle,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = subtitleColor,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                )
                Text(
                    hint,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = hintColor,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Chat text entry without Material3 [androidx.compose.material3.TextField].
 * Root cause of the device “black bar”: TextField's DecorationBox keeps a themed container
 * min-height even when [androidx.compose.material3.TextFieldDefaults.colors] container is Transparent.
 */
@Composable
fun RowScope.FlowVoiceInputChatField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    textColor: Color,
    hintColor: Color,
    cursorColor: Color,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) {
    Box(
        modifier = modifier
            .weight(1f)
            .heightIn(min = 20.dp, max = 96.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
        contentAlignment = if (value.isBlank()) Alignment.Center else Alignment.CenterStart,
    ) {
        if (value.isBlank()) {
            Text(
                hint,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = hintColor,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            textStyle = TextStyle(
                color = textColor,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                textAlign = if (value.isBlank()) TextAlign.Center else TextAlign.Start,
            ),
            cursorBrush = SolidColor(cursorColor),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { onSend() }),
            maxLines = 4,
            singleLine = false,
        )
    }
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
private fun FlowInputPhoneOrOrbSlot(
    orbExpression: V3OrbExpression?,
    phoneEnabled: Boolean,
    onPhoneClick: () -> Unit,
) {
    val badgeBrush = remember {
        Brush.linearGradient(listOf(Color(0xFF4285F4), Color(0xFF9B72CB), Color(0xFF38BDF8)))
    }
    val showOrb = orbExpression != null
    Box(
        Modifier
            .size(FlowBarTrailingSize)
            .clip(CircleShape)
            .background(
                if (showOrb) badgeBrush
                else if (phoneEnabled) Brush.linearGradient(listOf(Color(0xFF2E7D5A), Color(0xFF3D9B72)))
                else Brush.linearGradient(listOf(Color(0x44151C24), Color(0x44151C24))),
            )
            .then(
                if (!showOrb && phoneEnabled) {
                    Modifier.border(0.8.dp, Color(0xFF7BE0B2), CircleShape)
                } else {
                    Modifier
                },
            )
            .semantics { contentDescription = "开始语音" }
            .clickable(enabled = phoneEnabled && !showOrb, role = Role.Button, onClick = onPhoneClick),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = orbExpression,
            transitionSpec = {
                (fadeIn(tween(220)) + scaleIn(initialScale = 0.82f, animationSpec = tween(220)))
                    .togetherWith(
                        fadeOut(tween(180)) + scaleOut(targetScale = 0.82f, animationSpec = tween(180)),
                    )
                    .using(SizeTransform(clip = false))
            },
            label = "flow_input_phone_orb",
        ) { expr ->
            if (expr == null) {
                Icon(
                    imageVector = Icons.Filled.Phone,
                    contentDescription = null,
                    tint = if (phoneEnabled) Color.White else Color(0x88FFFFFF),
                    modifier = Modifier.size(19.dp),
                )
            } else {
                V3Orb(
                    mode = V3OrbMode.Animated,
                    expression = expr,
                    size = 36.dp,
                )
            }
        }
    }
}