package com.aqaraassistant.app.assistant

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.text.style.TextAlign
import com.aqaraassistant.app.R
import com.aqaraassistant.app.home.V3FlowVoiceInputBar
import com.aqaraassistant.app.home.assistantFlowTrailingOrb
import androidx.compose.ui.res.stringResource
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqaraassistant.designsystem.V3Destination
import com.aqaraassistant.designsystem.V3Glass

enum class V3AssistantMode { Idle, Listening, Processing, Speaking, Error }

/** Maps a chat/voice mode to the orb expression (same mapping as the voice call surface). */
private fun orbExpressionFor(mode: V3AssistantMode): com.aqaraassistant.designsystem.V3OrbExpression = when (mode) {
    V3AssistantMode.Idle -> com.aqaraassistant.designsystem.V3OrbExpression.Idle
    V3AssistantMode.Listening -> com.aqaraassistant.designsystem.V3OrbExpression.Listening
    V3AssistantMode.Processing -> com.aqaraassistant.designsystem.V3OrbExpression.Thinking
    V3AssistantMode.Speaking -> com.aqaraassistant.designsystem.V3OrbExpression.Speaking
    V3AssistantMode.Error -> com.aqaraassistant.designsystem.V3OrbExpression.Error
}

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
    val voiceUserCaption: String? = null,
    val voiceReplyCaption: String? = null,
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
 * 1) DeepSeek-style Chat UI:
 *    - Single-tap input box for keyboard text input; press-and-hold input box for Doubao STT (release sends).
 *    - Right phone button enters bidirectional Doubao real-time voice call + MCP control.
 * 2) Full-screen Voice Call UI (opened from Home "和家聊聊" or Chat phone icon).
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
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val startHold by rememberUpdatedState(onStartHoldToTalk)
    val releaseHold by rememberUpdatedState(onReleaseHoldToTalk)
    val micGranted by rememberUpdatedState(state.microphonePermissionGranted)
    val requestMic by rememberUpdatedState(onRequestMicrophonePermission)
    val voiceReady by rememberUpdatedState(state.voiceEnabled)
    val textEnabled by rememberUpdatedState(state.textEntryEnabled)

    LaunchedEffect(state.messages.size, state.messages.lastOrNull()?.text?.length) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    val dismissKeyboard: () -> Unit = {
        focusManager.clearFocus()
        keyboard?.hide()
    }
    val send: () -> Unit = {
        if (canSend) {
            onSendMessage(draft.trim())
            draft = ""
            dismissKeyboard()
        }
    }

    Box(modifier.fillMaxSize().background(Color(0xFF10151B))) {
        FrostedBackdrop(roomBackdrop)
        Column(
            modifier = Modifier.fillMaxSize()
                .statusBarsPadding()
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

            if (state.messages.isEmpty()) {
                Box(
                    Modifier.weight(1f).fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = dismissKeyboard,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(horizontal = 20.dp),
                    ) {
                        com.aqaraassistant.designsystem.V3Orb(
                            mode = com.aqaraassistant.designsystem.V3OrbMode.Animated,
                            expression = orbExpressionFor(state.mode),
                        )
                        Text("有什么可以帮你？", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "单击输入栏打字发送，长按「按下说话」松手发送；右侧电话图标可与豆包实时语音通话并控制智能家居。",
                            color = SecondaryText,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = dismissKeyboard,
                        ),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.messages, key = { it.id }) { msg ->
                        ChatBubble(msg)
                    }
                    if (state.mode == V3AssistantMode.Processing) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Start,
                            ) {
                                com.aqaraassistant.designsystem.V3Orb(
                                    mode = com.aqaraassistant.designsystem.V3OrbMode.Animated,
                                    expression = com.aqaraassistant.designsystem.V3OrbExpression.Thinking,
                                    size = 48.dp,
                                )
                            }
                        }
                    }
                }
            }

            val flowActive = state.holdToTalkActive || assistantFlowTrailingOrb(state.mode, state.holdToTalkActive) != null
            val palette = com.aqaraassistant.designsystem.LocalV3Glass.current
            V3FlowVoiceInputBar(
                highContrast = false,
                active = flowActive,
                onBarShortTap = {
                    if (textEnabled) {
                        focusRequester.requestFocus()
                        keyboard?.show()
                    }
                },
                onLongPressStart = {
                    keyboard?.hide()
                    if (!voiceReady) return@V3FlowVoiceInputBar
                    if (!micGranted) {
                        requestMic()
                    } else {
                        startHold()
                    }
                },
                onLongPressRelease = releaseHold,
                trailingOrbExpression = assistantFlowTrailingOrb(state.mode, state.holdToTalkActive),
                onPhoneClick = {
                    if (state.microphonePermissionGranted) onStartVoice()
                    else onRequestMicrophonePermission()
                },
                phoneEnabled = state.voiceEnabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .navigationBarsPadding()
                    .imePadding(),
                alternateTrailing = if (draft.isNotBlank() && !state.holdToTalkActive) {
                    {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .clip(CircleShape)
                                .background(if (canSend) Color(0xFF3E8EDE) else Color(0x40FFFFFF))
                                .clickable(enabled = canSend, role = Role.Button, onClick = send)
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("发送", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                } else {
                    null
                },
                centerContent = {
                    when {
                        state.holdToTalkActive -> {
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                Text(
                                    text = state.holdToTalkTranscript?.takeIf { it.isNotBlank() }
                                        ?.let { "🎙 $it（松手发送）" }
                                        ?: "🎙 正在聆听… 松手自动发送",
                                    color = palette.onGlass,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                        !state.textEntryEnabled -> {
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                Text(
                                    "请先在「我的」配置 API Key",
                                    color = palette.secondaryText,
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                        else -> {
                            TextField(
                                value = draft,
                                onValueChange = { draft = it },
                                modifier = Modifier.weight(1f).focusRequester(focusRequester),
                                placeholder = {
                                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        Text(
                                            stringResource(R.string.input_hold_to_talk),
                                            fontSize = 12.sp,
                                            color = palette.secondaryText,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                },
                                maxLines = 3,
                                textStyle = androidx.compose.ui.text.TextStyle(
                                    color = palette.onGlass,
                                    fontSize = 14.sp,
                                    textAlign = if (draft.isBlank()) TextAlign.Center else TextAlign.Start,
                                ),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(onSend = { send() }),
                                colors = TextFieldDefaults.colors(
                                    focusedTextColor = palette.onGlass,
                                    unfocusedTextColor = palette.onGlass,
                                    cursorColor = SecondaryText,
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent,
                                ),
                            )
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun ChatBubble(
    message: V3ChatMessage,
    pending: Boolean = false,
) {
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
    val glassBorder = if (pending) Color(0x44FFFFFF) else Color(0x33FFFFFF)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = alignment) {
        Box(
            Modifier
                .widthIn(max = 310.dp)
                .clip(shape)
                .background(bubbleColor.copy(alpha = if (pending) 0.52f else bubbleColor.alpha))
                .border(0.8.dp, glassBorder, shape)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(
                text = message.text.ifBlank { if (message.streaming || pending) "…" else "" },
                color = when {
                    message.role == V3ChatRole.Tool -> Color(0xFFA8F0D8)
                    pending -> Color.White.copy(alpha = 0.82f)
                    else -> Color.White
                },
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
    val listState = rememberLazyListState()
    val statusLine = when (state.mode) {
        V3AssistantMode.Idle -> "语音通话已就绪"
        V3AssistantMode.Listening -> "我在听，请说话…"
        V3AssistantMode.Processing -> "正在思考与执行…"
        V3AssistantMode.Speaking -> "豆包正在回复…"
        V3AssistantMode.Error -> "连接异常，可点击重连"
    }
    val liveUserLine = state.voiceUserCaption?.trim().orEmpty()
    val showLiveUser = state.mode == V3AssistantMode.Listening && liveUserLine.isNotBlank()
    val lastUserInThread = state.messages.lastOrNull { it.role == V3ChatRole.User }?.text?.trim()
    val liveDiffersFromLast = showLiveUser && liveUserLine != lastUserInThread

    LaunchedEffect(state.messages.size, liveUserLine, state.mode) {
        val extra = if (liveDiffersFromLast) 1 else 0
        val target = state.messages.size + extra - 1
        if (target >= 0) {
            listState.animateScrollToItem(target)
        }
    }

    BoxWithConstraints(modifier.fillMaxSize().background(Color(0xFF10151B))) {
        val screenHeight = maxHeight
        val orbSize = minOf(maxWidth * (260f / 390f), screenHeight * (260f / 860f), 260.dp)
        FrostedBackdrop(roomBackdrop)

        Column(
            modifier = Modifier.fillMaxSize()
                .statusBarsPadding().navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 12.dp),
        ) {
            Text("LIVE  /  豆包实时语音通话", color = Color.White, fontSize = 13.sp, lineHeight = 20.sp)
            Spacer(Modifier.height(4.dp))
            Text(
                state.connectionLabel ?: "大模型 + Aqara MCP 已接入",
                color = SecondaryText,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
            Spacer(Modifier.height(10.dp))
            val orbExpression = when (state.mode) {
                V3AssistantMode.Idle -> com.aqaraassistant.designsystem.V3OrbExpression.Idle
                V3AssistantMode.Listening -> com.aqaraassistant.designsystem.V3OrbExpression.Listening
                V3AssistantMode.Processing -> com.aqaraassistant.designsystem.V3OrbExpression.Thinking
                V3AssistantMode.Speaking -> com.aqaraassistant.designsystem.V3OrbExpression.Speaking
                V3AssistantMode.Error -> com.aqaraassistant.designsystem.V3OrbExpression.Error
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                com.aqaraassistant.designsystem.V3Orb(
                    mode = com.aqaraassistant.designsystem.V3OrbMode.Animated,
                    expression = orbExpression,
                    modifier = Modifier.size(orbSize),
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                statusLine,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite },
                color = SecondaryText,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                textAlign = TextAlign.Center,
            )
            if (state.mode == V3AssistantMode.Listening) {
                Text(
                    "说完停顿约 1 秒将自动发给 AI",
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    color = SecondaryText.copy(alpha = 0.72f),
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(state.messages, key = { it.id }) { msg ->
                    ChatBubble(msg)
                }
                if (liveDiffersFromLast) {
                    item("live-user") {
                        ChatBubble(
                            message = V3ChatMessage(
                                id = -1L,
                                role = V3ChatRole.User,
                                text = liveUserLine,
                                streaming = true,
                            ),
                            pending = true,
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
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
    val palette = com.aqaraassistant.designsystem.LocalV3Glass.current
    Box(Modifier.fillMaxSize().background(palette.baseBg)) {
        Image(
            roomBackdrop, null,
            Modifier.fillMaxSize().blur(10.dp),
            contentScale = ContentScale.Crop,
        )
        Box(Modifier.fillMaxSize().background(palette.roomScrim))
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
