package com.aqaraassistant.app.assistant

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqaraassistant.designsystem.V3Destination
import com.aqaraassistant.designsystem.V3Glass

enum class V3AssistantMode { Idle, Listening, Processing, Speaking, Error }

enum class V3ChatRole { User, Assistant, Tool }

@Immutable
data class V3ChatMessage(
    val id: Long,
    val role: V3ChatRole,
    val text: String,
    val streaming: Boolean = false,
)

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
    val voiceCallMode: Boolean = false,
    val voiceEndLabel: String = "挂断",
    val muted: Boolean = false,
    val textEntryEnabled: Boolean = true,
    val holdToTalkActive: Boolean = false,
    val holdToTalkTranscript: String? = null,
    val messages: List<V3ChatMessage> = emptyList(),
)

private val Scrim = Color(0x8810151B)
private val SecondaryText = Color(0xFFCFE3EE)
private val UserBubbleFill = Color(0xCC2C4966)
private val AssistantBubbleFill = Color(0x70151C24)
private val ToolBubbleFill = Color(0x551F3A3A)
private val HangUpRed = Color(0xFFE05252)

/**
 * Dual-mode AI surface:
 * 1) DeepSeek-style Chat UI (default when opening middle "AI" tab):
 *    - Scrollable message history with streaming text & inline MCP tool status pills
 *    - Bottom input bar with text send, hold-to-talk Doubao STT (release sends), and phone call button
 * 2) Full-screen Doubao Real-time Voice Call UI (opened from Home "和家聊聊" or Chat phone icon):
 *    - Immersive orb, live captions, continuous conversation loop, mute/interrupt/hang-up controls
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
    onStartHoldToTalk: () -> Unit = {},
    onReleaseHoldToTalk: () -> Unit = {},
    onClearChat: () -> Unit = {},
    onSelectDestination: ((V3Destination) -> Unit)? = null,
) {
    if (state.voiceCallMode) {
        V3VoiceCallSurface(
            state = state,
            roomBackdrop = roomBackdrop,
            orb = orb,
            onStartVoice = onStartVoice,
            onRequestMicrophonePermission = onRequestMicrophonePermission,
            onEndVoice = onEndVoice,
            onSetMuted = onSetMuted,
            onInterruptVoice = onInterruptVoice,
            modifier = modifier,
        )
    } else {
        V3ChatSurface(
            state = state,
            roomBackdrop = roomBackdrop,
            onStartVoice = onStartVoice,
            onRequestMicrophonePermission = onRequestMicrophonePermission,
            onSendMessage = onSendMessage,
            onStartHoldToTalk = onStartHoldToTalk,
            onReleaseHoldToTalk = onReleaseHoldToTalk,
            onClearChat = onClearChat,
            onSelectDestination = onSelectDestination,
            modifier = modifier,
        )
    }
}

@Composable
private fun V3ChatSurface(
    state: V3AssistantUiState,
    roomBackdrop: Painter,
    onStartVoice: () -> Unit,
    onRequestMicrophonePermission: () -> Unit,
    onSendMessage: (String) -> Unit,
    onStartHoldToTalk: () -> Unit,
    onReleaseHoldToTalk: () -> Unit,
    onClearChat: () -> Unit,
    onSelectDestination: ((V3Destination) -> Unit)?,
    modifier: Modifier,
) {
    var draft by remember { mutableStateOf("") }
    val canSend = state.textEntryEnabled && draft.isNotBlank() && state.mode != V3AssistantMode.Processing
    val listState = rememberLazyListState()
    val startHold by rememberUpdatedState(onStartHoldToTalk)
    val releaseHold by rememberUpdatedState(onReleaseHoldToTalk)
    val micGranted by rememberUpdatedState(state.microphonePermissionGranted)
    val requestMic by rememberUpdatedState(onRequestMicrophonePermission)
    val voiceReady by rememberUpdatedState(state.voiceEnabled)

    LaunchedEffect(state.messages.size, state.messages.lastOrNull()?.text?.length) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    val send: () -> Unit = {
        if (canSend) {
            onSendMessage(draft.trim())
            draft = ""
        }
    }

    Box(modifier.fillMaxSize().background(Color(0xFF10151B))) {
        FrostedBackdrop(roomBackdrop)
        Column(
            modifier = Modifier.fillMaxSize()
                .statusBarsPadding().navigationBarsPadding().imePadding()
                .padding(horizontal = 18.dp, vertical = 12.dp),
        ) {
            // Top bar
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("AI 助手", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        state.connectionLabel ?: "连接状态未知",
                        color = SecondaryText,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (state.messages.isNotEmpty()) {
                        Box(
                            Modifier.clip(RoundedCornerShape(14.dp))
                                .background(Color(0x54171C24))
                                .clickable(role = Role.Button, onClick = onClearChat)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text("新对话", color = SecondaryText, fontSize = 12.sp)
                        }
                    }
                    if (onSelectDestination != null) {
                        Box(
                            Modifier.clip(RoundedCornerShape(14.dp))
                                .background(Color(0x54171C24))
                                .clickable(role = Role.Button) { onSelectDestination(V3Destination.Home) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text("家", color = Color.White, fontSize = 12.sp)
                        }
                    }
                }
            }

            // Status / Hint banner
            state.statusLabel?.takeIf { it.isNotBlank() }?.let { status ->
                Spacer(Modifier.height(4.dp))
                Text(
                    status,
                    color = SecondaryText,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }

            Spacer(Modifier.height(10.dp))

            // Chat message stream
            if (state.messages.isEmpty()) {
                Box(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(horizontal = 20.dp),
                    ) {
                        Text("有什么可以帮你？", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "支持文字聊天、长按语音转文字发送、电话语音通话，以及直接控制 Aqara 灯光与场景。",
                            color = SecondaryText,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.messages, key = { it.id }) { msg ->
                        ChatBubble(msg)
                    }
                }
            }

            // Live Hold-to-Talk overlay banner
            if (state.holdToTalkActive) {
                Box(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xCC1E3A54))
                        .border(1.dp, Color(0xFF7FD7FF), RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = state.holdToTalkTranscript?.takeIf { it.isNotBlank() }
                            ?.let { "正在听：$it（松手发送）" }
                            ?: "正在聆听… 松手自动发送",
                        color = Color.White,
                        fontSize = 14.sp,
                    )
                }
            }

            // Bottom DeepSeek-style Composer Bar:
            // [Hold-to-Talk / Text Field] [Send] [Phone Call Button]
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Hold-to-talk mic button (press & hold -> Doubao STT -> release sends directly)
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(if (state.holdToTalkActive) Color(0xFF3E8EDE) else V3Glass.Fill)
                        .border(V3Glass.BorderWidth, if (state.holdToTalkActive) Color(0xFF9CD4FF) else V3Glass.Border, CircleShape)
                        .semantics { contentDescription = "长按语音输入" }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                if (!voiceReady) {
                                    waitForUpOrCancellation()
                                    return@awaitEachGesture
                                }
                                if (!micGranted) {
                                    requestMic()
                                    waitForUpOrCancellation()
                                    return@awaitEachGesture
                                }
                                startHold()
                                waitForUpOrCancellation()
                                releaseHold()
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (state.holdToTalkActive) "●" else "🎙", fontSize = 18.sp, color = Color.White)
                }

                // Text Input Field (disabled when unconfigured so offline CI check stays green)
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    enabled = state.textEntryEnabled,
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(
                            if (state.textEntryEnabled) "输入消息，或按住左侧麦克风说话" else "请先在「我的」配置 API Key",
                            fontSize = 13.sp,
                            color = SecondaryText.copy(alpha = 0.75f),
                        )
                    },
                    maxLines = 3,
                    shape = RoundedCornerShape(22.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        disabledTextColor = SecondaryText.copy(alpha = 0.5f),
                        cursorColor = SecondaryText,
                        focusedContainerColor = V3Glass.Fill,
                        unfocusedContainerColor = V3Glass.Fill,
                        disabledContainerColor = Color(0x40151C24),
                        focusedBorderColor = SecondaryText,
                        unfocusedBorderColor = V3Glass.Border,
                        disabledBorderColor = Color(0x33FFFFFF),
                    ),
                )

                if (draft.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 46.dp)
                            .clip(CircleShape)
                            .background(if (canSend) Color(0xFF3E8EDE) else Color(0x40FFFFFF))
                            .clickable(enabled = canSend, role = Role.Button, onClick = send)
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("发送", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                } else {
                    // Phone Call Icon button -> enters Doubao Real-time Voice Call mode
                    // Keeps exact contentDescription "开始语音" for offline CI verification.
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(if (state.voiceEnabled) Color(0xFF2E7D5A) else Color(0x44151C24))
                            .border(V3Glass.BorderWidth, if (state.voiceEnabled) Color(0xFF7BE0B2) else V3Glass.Border, CircleShape)
                            .semantics { contentDescription = "开始语音" }
                            .clickable(
                                enabled = state.voiceEnabled,
                                role = Role.Button,
                                onClick = {
                                    if (state.microphonePermissionGranted) onStartVoice()
                                    else onRequestMicrophonePermission()
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("📞", fontSize = 18.sp, color = if (state.voiceEnabled) Color.White else Color.White.copy(alpha = 0.4f))
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(message: V3ChatMessage) {
    val alignment = when (message.role) {
        V3ChatRole.User -> Alignment.End
        V3ChatRole.Assistant, V3ChatRole.Tool -> Alignment.Start
    }
    val bubbleColor = when (message.role) {
        V3ChatRole.User -> UserBubbleFill
        V3ChatRole.Assistant -> AssistantBubbleFill
        V3ChatRole.Tool -> ToolBubbleFill
    }
    val shape = RoundedCornerShape(
        topStart = 18.dp,
        topEnd = 18.dp,
        bottomStart = if (message.role == V3ChatRole.User) 18.dp else 6.dp,
        bottomEnd = if (message.role == V3ChatRole.User) 6.dp else 18.dp,
    )
    Column(Modifier.fillMaxWidth(), horizontalAlignment = alignment) {
        Box(
            Modifier
                .widthIn(max = 310.dp)
                .clip(shape)
                .background(bubbleColor)
                .border(0.8.dp, Color(0x33FFFFFF), shape)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(
                text = message.text.ifBlank { if (message.streaming) "…" else "" },
                color = if (message.role == V3ChatRole.Tool) Color(0xFFA8F0D8) else Color.White,
                fontSize = if (message.role == V3ChatRole.Tool) 13.sp else 15.sp,
                lineHeight = if (message.role == V3ChatRole.Tool) 18.sp else 22.sp,
            )
        }
    }
}

@Composable
private fun V3VoiceCallSurface(
    state: V3AssistantUiState,
    roomBackdrop: Painter,
    orb: Painter,
    onStartVoice: () -> Unit,
    onRequestMicrophonePermission: () -> Unit,
    onEndVoice: () -> Unit,
    onSetMuted: (Boolean) -> Unit,
    onInterruptVoice: (() -> Unit)?,
    modifier: Modifier,
) {
    val microphoneMuted = state.voiceSessionActive && state.muted
    val displayHeadline = if (state.mode == V3AssistantMode.Listening && microphoneMuted) {
        "麦克风已静音"
    } else {
        state.headline ?: when (state.mode) {
            V3AssistantMode.Idle -> "语音通话已就绪"
            V3AssistantMode.Listening -> "我在听…"
            V3AssistantMode.Processing -> "正在思考与执行…"
            V3AssistantMode.Speaking -> "正在播报…"
            V3AssistantMode.Error -> "连接中断"
        }
    }
    val displayStatus = if (state.mode == V3AssistantMode.Listening && microphoneMuted) {
        "已暂停麦克风输入"
    } else {
        state.statusLabel
    }

    BoxWithConstraints(modifier.fillMaxSize().background(Color(0xFF10151B))) {
        val screenHeight = maxHeight
        val orbSize = minOf(maxWidth * (260f / 390f), screenHeight * (260f / 860f), 260.dp)
        FrostedBackdrop(roomBackdrop)

        Column(
            modifier = Modifier.fillMaxSize()
                .statusBarsPadding().navigationBarsPadding()
                .padding(start = 28.dp, end = 28.dp, bottom = minOf(28.dp, screenHeight * 0.04f)),
        ) {
            Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Spacer(Modifier.height(minOf(36.dp, screenHeight * 0.04f)))
                Text("LIVE  /  豆包实时语音通话", color = Color.White, fontSize = 13.sp, lineHeight = 20.sp)
                Spacer(Modifier.height(8.dp))
                Text(
                    state.connectionLabel ?: "大模型 + Aqara MCP 已接入",
                    color = SecondaryText,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                )
                Spacer(Modifier.height(minOf(36.dp, screenHeight * 0.04f)))
                Image(
                    painter = orb,
                    contentDescription = null,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                        .size(orbSize).clip(CircleShape),
                    contentScale = ContentScale.Crop,
                )
                Spacer(Modifier.height(24.dp))
                Text(
                    displayHeadline,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = Color.White,
                    fontSize = 28.sp,
                    lineHeight = 35.sp,
                )
                state.detail?.takeIf(String::isNotBlank)?.let { detail ->
                    Spacer(Modifier.height(12.dp))
                    Text(detail, color = Color.White.copy(alpha = 0.92f), fontSize = 16.sp, lineHeight = 23.sp)
                }
                displayStatus?.takeIf(String::isNotBlank)?.let { status ->
                    Spacer(Modifier.height(20.dp))
                    val shape = RoundedCornerShape(20.dp)
                    Box(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .background(V3Glass.Fill, shape).border(V3Glass.BorderWidth, V3Glass.Border, shape)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(status, color = SecondaryText, fontSize = 13.sp)
                    }
                }
            }

            // Call controls bar
            Row(
                modifier = Modifier.align(Alignment.CenterHorizontally)
                    .widthIn(max = 320.dp).fillMaxWidth().heightIn(min = 66.dp)
                    .background(V3Glass.Fill, CircleShape).border(V3Glass.BorderWidth, V3Glass.Border, CircleShape)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                if (state.voiceSessionActive) {
                    if (state.mode == V3AssistantMode.Listening) {
                        AssistantControl("发给AI", modifier = Modifier.weight(1f), onClick = onEndVoice)
                    } else if (onInterruptVoice != null) {
                        AssistantControl("打断", modifier = Modifier.weight(1f), onClick = onInterruptVoice)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .background(HangUpRed)
                            .clickable(role = Role.Button) {
                                onSetMuted(true)
                                onInterruptVoice?.invoke() ?: onEndVoice()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("挂断", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    AssistantControl(
                        label = if (state.voiceEnabled && !state.microphonePermissionGranted) "允许麦克风" else "开始通话",
                        enabled = state.voiceEnabled,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (state.microphonePermissionGranted) onStartVoice()
                            else onRequestMicrophonePermission()
                        },
                    )
                    AssistantControl("返回", modifier = Modifier.weight(1f), onClick = {
                        onSetMuted(true)
                        onInterruptVoice?.invoke() ?: onEndVoice()
                    })
                }
            }
        }
    }
}

@Composable
private fun FrostedBackdrop(roomBackdrop: Painter) {
    val panelShape = RoundedCornerShape(34.dp)
    Box(Modifier.fillMaxSize()) {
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
        Text(label, fontSize = 15.sp)
    }
}
