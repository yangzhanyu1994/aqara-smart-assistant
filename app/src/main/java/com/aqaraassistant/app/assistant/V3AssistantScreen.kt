package com.aqaraassistant.app.assistant

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqaraassistant.designsystem.V3Glass

enum class V3AssistantMode { Idle, Listening, Processing, Speaking, Error }

/**
 * Snapshot from the host, not inferred from a tap. [muted] describes microphone input only.
 * Supply a completion headline or execution status only when actual results support it.
 */
@Immutable
data class V3AssistantUiState(
    val mode: V3AssistantMode = V3AssistantMode.Idle,
    val connectionLabel: String? = null,
    val headline: String? = null,
    val detail: String? = null,
    val statusLabel: String? = null,
    val voiceEnabled: Boolean = false,
    val microphonePermissionGranted: Boolean = false,
    val voiceSessionActive: Boolean = false,
    val voiceEndLabel: String = "结束",
    val muted: Boolean = false,
    val textEntryEnabled: Boolean = true,
)

private val Scrim = Color(0x7810151B)
private val SecondaryText = Color(0xFFCFE3EE)

/**
 * V3 frames 15:100 and 15:115. The host provides each mode's original room and orb
 * from packaged assets. No microphone, speech, provider, or device operation lives here.
 */
@Composable
fun V3AssistantScreen(
    state: V3AssistantUiState,
    roomBackdrop: Painter,
    orb: Painter,
    onStartVoice: () -> Unit,
    onRequestMicrophonePermission: () -> Unit,
    onEndVoice: () -> Unit,
    onSetMuted: (Boolean) -> Unit,
    onSendMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    onInterruptVoice: (() -> Unit)? = null,
) {
    var keyboardOpen by rememberSaveable { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    val showComposer = keyboardOpen && state.textEntryEnabled
    val canSend = showComposer && draft.isNotBlank()
    val send: () -> Unit = {
        if (canSend) {
            onSendMessage(draft.trim())
            draft = ""
        }
    }
    val microphoneMuted = state.voiceSessionActive && state.muted
    val displayHeadline = if (state.mode == V3AssistantMode.Listening && microphoneMuted) {
        "麦克风已静音"
    } else {
        state.headline ?: when (state.mode) {
            V3AssistantMode.Idle -> "有什么可以帮你？"
            V3AssistantMode.Listening -> "我在听。"
            V3AssistantMode.Processing -> "正在处理…"
            V3AssistantMode.Speaking -> "正在播报。"
            V3AssistantMode.Error -> "暂时无法继续。"
        }
    }
    val displayStatus = if (state.mode == V3AssistantMode.Listening && microphoneMuted) {
        "已暂停麦克风输入"
    } else {
        state.statusLabel
    }

    BoxWithConstraints(modifier.fillMaxSize().background(Color(0xFF10151B))) {
        val screenHeight = maxHeight
        val orbSize = minOf(maxWidth * (314f / 390f), screenHeight * (314f / 860f), 314.dp)
        val panelShape = RoundedCornerShape(34.dp)
        Image(roomBackdrop, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        Box(Modifier.matchParentSize().background(Scrim))
        Box(
            Modifier.matchParentSize()
                .drawWithCache {
                    val inset = 8.dp.toPx()
                    val outline = Path()
                    if (size.width > inset * 2 && size.height > inset * 2) {
                        outline.addRoundRect(
                            RoundRect(
                                Rect(inset, inset, size.width - inset, size.height - inset),
                                CornerRadius(34.dp.toPx()),
                            ),
                        )
                    }
                    onDrawWithContent {
                        clipPath(outline) { this@onDrawWithContent.drawContent() }
                    }
                }
                .blur(9.dp),
        ) {
            Image(roomBackdrop, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            Box(Modifier.matchParentSize().background(Scrim))
        }
        Box(
            Modifier.matchParentSize().padding(8.dp)
                .clip(panelShape).background(V3Glass.Fill).border(V3Glass.BorderWidth, V3Glass.Border, panelShape),
        )

        Column(
            modifier = Modifier.fillMaxSize()
                .statusBarsPadding().navigationBarsPadding().imePadding()
                .padding(start = 28.dp, end = 28.dp, bottom = minOf(25.dp, screenHeight * 0.03f)),
        ) {
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            ) {
                Spacer(Modifier.height(minOf(51.dp, screenHeight * 0.059f)))
                Text("LIVE  /  AQARA", color = Color.White, fontSize = 13.sp, lineHeight = 20.sp)
                Spacer(Modifier.height(15.dp))
                Text(
                    state.connectionLabel ?: "连接状态未知",
                    color = SecondaryText,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                )
                Spacer(Modifier.height(minOf(44.dp, screenHeight * 0.051f)))
                Image(
                    painter = orb,
                    contentDescription = null,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                        .size(orbSize).clip(CircleShape),
                    contentScale = ContentScale.Crop,
                )
                Spacer(Modifier.height(20.dp))
                Text(
                    displayHeadline,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = Color.White,
                    fontSize = 30.sp,
                    lineHeight = 37.sp,
                )
                state.detail?.takeIf(String::isNotBlank)?.let { detail ->
                    Spacer(Modifier.height(12.dp))
                    Text(detail, color = Color.White, fontSize = 16.sp, lineHeight = 23.sp)
                }
                displayStatus?.takeIf(String::isNotBlank)?.let { status ->
                    Spacer(Modifier.height(30.dp))
                    val shape = RoundedCornerShape(22.dp)
                    Box(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 66.dp)
                            .background(V3Glass.Fill, shape).border(V3Glass.BorderWidth, V3Glass.Border, shape)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(status, color = Color.White, fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
            if (showComposer) {
                val focusRequester = remember { FocusRequester() }
                LaunchedEffect(focusRequester) { focusRequester.requestFocus() }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier.weight(1f).focusRequester(focusRequester),
                        label = { Text("输入消息") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { send() }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            cursorColor = SecondaryText,
                            focusedContainerColor = V3Glass.Fill,
                            unfocusedContainerColor = V3Glass.Fill,
                            focusedLabelColor = Color.White,
                            unfocusedLabelColor = SecondaryText,
                            focusedBorderColor = SecondaryText,
                            unfocusedBorderColor = V3Glass.Border,
                        ),
                    )
                    AssistantControl("发送", enabled = canSend, onClick = send)
                }
            }
            Row(
                modifier = Modifier.align(Alignment.CenterHorizontally)
                    .widthIn(max = 294.dp).fillMaxWidth().heightIn(min = 64.dp)
                    .background(V3Glass.Fill, CircleShape).border(V3Glass.BorderWidth, V3Glass.Border, CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.voiceSessionActive) {
                    if (onInterruptVoice != null) {
                        if (state.voiceEndLabel == "结束录音") {
                            AssistantControl("取消", modifier = Modifier.weight(1f), onClick = onInterruptVoice)
                        }
                    } else AssistantControl(
                        label = if (microphoneMuted) "取消静音" else "静音",
                        enabled = state.voiceEnabled && state.microphonePermissionGranted,
                        modifier = Modifier.weight(1f).semantics {
                            stateDescription = if (microphoneMuted) "麦克风已静音" else "麦克风未静音"
                        },
                        onClick = { onSetMuted(!microphoneMuted) },
                    )
                    AssistantControl(state.voiceEndLabel, modifier = Modifier.weight(1f), onClick = onEndVoice)
                } else {
                    AssistantControl(
                        label = if (state.voiceEnabled && !state.microphonePermissionGranted) "允许麦克风" else "开始语音",
                        enabled = state.voiceEnabled,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (state.microphonePermissionGranted) onStartVoice()
                            else onRequestMicrophonePermission()
                        },
                    )
                }
                AssistantControl(
                    label = if (showComposer) "关闭键盘" else "键盘",
                    enabled = state.textEntryEnabled,
                    modifier = Modifier.weight(1f),
                    onClick = { keyboardOpen = !keyboardOpen },
                )
                if (state.voiceSessionActive) Spacer(Modifier.weight(0.72f))
            }
        }
    }
}

@Composable
private fun AssistantControl(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
        colors = ButtonDefaults.textButtonColors(
            contentColor = Color.White,
            disabledContentColor = Color.White.copy(alpha = 0.42f),
        ),
    ) {
        Text(label, fontSize = 16.sp)
    }
}
