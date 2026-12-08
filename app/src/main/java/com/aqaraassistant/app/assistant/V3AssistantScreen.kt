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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import com.aqaraassistant.app.R
import com.aqaraassistant.app.home.FlowVoiceInputChatField
import com.aqaraassistant.app.home.FlowVoiceInputIdleHint
import com.aqaraassistant.app.home.V3BottomChrome
import com.aqaraassistant.app.home.V3FlowVoiceInputBar
import com.aqaraassistant.app.home.v3BottomChromeHorizontal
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
import androidx.compose.ui.graphics.Brush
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
    /** Full-screen voice call: primary status under the orb (正在听… / 网络断开 / …). */
    val voiceCallStatusLine: String? = null,
    val voiceShowReconnect: Boolean = false,
    val voiceMcpOnline: Boolean = true,
    val voiceModelChip: String? = null,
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
    onExitVoiceCall: () -> Unit = {},
    onOpenTextEntry: (() -> Unit)? = null,
) {
    if (state.voiceCallMode) {
        V3VoiceCallSurface(
            state = state,
            roomBackdrop = roomBackdrop,
            onStartVoice = onStartVoice,
            onRequestMicrophonePermission = onRequestMicrophonePermission,
            onEndVoice = onEndVoice,
            onSetMuted = onSetMuted,
            onInterruptVoice = onInterruptVoice,
            onExitVoiceCall = onExitVoiceCall,
            onOpenTextEntry = onOpenTextEntry,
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
                    Text(
                        stringResource(R.string.assistant_screen_title),
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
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
                            "单击输入栏打字发送，长按「按下说话」松手发送；右侧电话图标可发起实时语音通话并控制智能家居。",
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
                    .v3BottomChromeHorizontal()
                    .padding(top = V3BottomChrome.BarGap)
                    .navigationBarsPadding()
                    .imePadding(),
                alternateTrailing = if (draft.isNotBlank() && !state.holdToTalkActive) {
                    {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 42.dp)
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
                            val live = state.holdToTalkTranscript?.takeIf { it.isNotBlank() }
                            val label = when {
                                live == null -> "🎙 正在聆听… 松手自动转写"
                                live.startsWith("⏳") -> live
                                else -> "🎙 $live（松手发送）"
                            }
                            FlowVoiceInputIdleHint(
                                hint = label,
                                hintColor = palette.onGlass,
                            )
                        }
                        !state.textEntryEnabled -> {
                            val disabledHint = when {
                                state.mode == V3AssistantMode.Processing -> "正在推理思考中…"
                                state.connectionLabel?.contains("端侧") == true -> "请先在「我的」加载端侧模型"
                                else -> "请先在「我的」配置 API Key"
                            }
                            FlowVoiceInputIdleHint(
                                hint = disabledHint,
                                hintColor = palette.secondaryText,
                            )
                        }
                        else -> {
                            FlowVoiceInputChatField(
                                value = draft,
                                onValueChange = { draft = it },
                                hint = stringResource(R.string.input_hold_to_talk),
                                textColor = palette.onGlass,
                                hintColor = palette.secondaryText,
                                cursorColor = SecondaryText,
                                onSend = send,
                                focusRequester = focusRequester,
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
            val displayRaw = message.text.ifBlank { if (message.streaming || pending) "…" else "" }
            Text(
                text = formatBoldMarkdown(displayRaw),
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

private val boldMarkdownRegex = Regex("""\*\*(.+?)\*\*""")

private fun formatBoldMarkdown(raw: String): AnnotatedString {
    if (!raw.contains("**")) return AnnotatedString(raw)
    return buildAnnotatedString {
        var cursor = 0
        for (match in boldMarkdownRegex.findAll(raw)) {
            if (match.range.first > cursor) {
                append(raw.substring(cursor, match.range.first))
            }
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                append(match.groupValues[1])
            }
            cursor = match.range.last + 1
        }
        if (cursor < raw.length) {
            append(raw.substring(cursor))
        }
    }
}

@Composable
private fun V3VoiceCallSurface(
    state: V3AssistantUiState,
    roomBackdrop: Painter,
    onStartVoice: () -> Unit,
    onRequestMicrophonePermission: () -> Unit,
    onEndVoice: () -> Unit,
    onSetMuted: (Boolean) -> Unit,
    onInterruptVoice: (() -> Unit)?,
    onExitVoiceCall: () -> Unit,
    onOpenTextEntry: (() -> Unit)?,
    modifier: Modifier,
) {
    val listState = rememberLazyListState()
    val statusLine = state.voiceCallStatusLine ?: "语音通话已就绪"
    val liveUserLine = state.voiceUserCaption?.trim().orEmpty()
    val replyLine = state.voiceReplyCaption?.trim().orEmpty()
    val showLiveUser = state.mode == V3AssistantMode.Listening && liveUserLine.isNotBlank()
    val showReplyCaption = replyLine.isNotBlank() &&
        state.mode in setOf(V3AssistantMode.Processing, V3AssistantMode.Speaking, V3AssistantMode.Error)
    val lastUserInThread = state.messages.lastOrNull { it.role == V3ChatRole.User }?.text?.trim()
    val liveDiffersFromLast = showLiveUser && liveUserLine != lastUserInThread
    val sheetExpanded = remember { mutableStateOf(true) }
    val palette = com.aqaraassistant.designsystem.LocalV3Glass.current

    LaunchedEffect(state.messages.size, liveUserLine, state.mode) {
        val extra = if (liveDiffersFromLast) 1 else 0
        val target = state.messages.size + extra - 1
        if (target >= 0) {
            listState.animateScrollToItem(target)
        }
    }

    BoxWithConstraints(modifier.fillMaxSize().background(palette.baseBg)) {
        val orbSize = minOf(maxWidth * 0.55f, maxHeight * 0.28f, 220.dp).coerceAtLeast(160.dp)
        FrostedBackdrop(roomBackdrop)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(WindowInsets.systemBars.asPaddingValues())
                .padding(horizontal = 16.dp),
        ) {
            VoiceCallTopBar(
                modelChip = state.voiceModelChip ?: "豆包语音",
                mcpOnline = state.voiceMcpOnline,
                onBack = onExitVoiceCall,
            )

            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                com.aqaraassistant.designsystem.V3Orb(
                    mode = com.aqaraassistant.designsystem.V3OrbMode.Animated,
                    expression = orbExpressionFor(state.mode),
                    modifier = Modifier.size(orbSize),
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        statusLine,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                    )
                    if (state.voiceShowReconnect) {
                        Spacer(Modifier.size(8.dp))
                        Box(
                            Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color(0xFF3E8EDE))
                                .clickable(role = Role.Button, onClick = onStartVoice)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("重连", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                if (state.mode == V3AssistantMode.Listening) {
                    Text(
                        "说完停顿约 1 秒将自动发给 AI",
                        modifier = Modifier.padding(top = 6.dp),
                        color = SecondaryText.copy(alpha = 0.78f),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                    )
                }
                if (showLiveUser || showReplyCaption) {
                    Spacer(Modifier.height(10.dp))
                    val caption = when {
                        showLiveUser -> liveUserLine
                        else -> replyLine
                    }
                    Text(
                        caption,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        color = SecondaryText,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                    )
                }
            }

            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                VoiceCallTranscriptSheet(
                    expanded = sheetExpanded.value,
                    onToggle = { sheetExpanded.value = !sheetExpanded.value },
                    listState = listState,
                    messages = state.messages,
                    liveDiffersFromLast = liveDiffersFromLast,
                    liveUserLine = liveUserLine,
                    maxSheetHeight = maxHeight,
                )
            }

            VoiceCallBottomControls(
                sessionActive = state.voiceSessionActive,
                muted = state.muted,
                voiceEnabled = state.voiceEnabled,
                microphoneGranted = state.microphonePermissionGranted,
                mode = state.mode,
                onToggleMute = { onSetMuted(!state.muted) },
                onStart = {
                    if (state.microphonePermissionGranted) onStartVoice()
                    else onRequestMicrophonePermission()
                },
                onHangUp = {
                    onInterruptVoice?.invoke() ?: onEndVoice()
                    onSetMuted(true)
                },
                onKeyboard = { onOpenTextEntry?.invoke() },
                onSendToAi = onEndVoice,
            )
        }
    }
}

@Composable
private fun VoiceCallTopBar(
    modelChip: String,
    mcpOnline: Boolean,
    onBack: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Text("←", color = Color.White, fontSize = 22.sp)
        }
        Text(
            "语音通话",
            modifier = Modifier.weight(1f),
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Row(
            Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0x54171C24))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (mcpOnline) Color(0xFF4CD97B) else Color(0xFFE05252)),
            )
            Text(
                modelChip,
                color = SecondaryText,
                fontSize = 11.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun VoiceCallTranscriptSheet(
    expanded: Boolean,
    onToggle: () -> Unit,
    listState: androidx.compose.foundation.lazy.LazyListState,
    messages: List<V3ChatMessage>,
    liveDiffersFromLast: Boolean,
    liveUserLine: String,
    maxSheetHeight: androidx.compose.ui.unit.Dp,
) {
    val sheetHeight = if (expanded) maxSheetHeight.coerceAtLeast(160.dp) else 52.dp
    Column(Modifier.fillMaxWidth().height(sheetHeight)) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(V3Glass.Fill)
                .border(V3Glass.BorderWidth, V3Glass.Border, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .clickable(role = Role.Button, onClick = onToggle)
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("对话记录", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(if (expanded) "收起" else "展开", color = SecondaryText, fontSize = 13.sp)
        }
        if (expanded) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp))
                    .background(V3Glass.Fill.copy(alpha = 0.92f))
                    .border(
                        V3Glass.BorderWidth,
                        V3Glass.Border,
                        RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp),
                    ),
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(messages, key = { it.id }) { msg -> ChatBubble(msg) }
                    if (liveDiffersFromLast) {
                        item("live-user") {
                            ChatBubble(
                                message = V3ChatMessage(-1L, V3ChatRole.User, liveUserLine, streaming = true),
                                pending = true,
                            )
                        }
                    }
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(paletteFadeTop(), Color.Transparent),
                            ),
                        )
                        .align(Alignment.TopCenter),
                )
            }
        }
    }
}

@Composable
private fun paletteFadeTop(): Color =
    com.aqaraassistant.designsystem.LocalV3Glass.current.baseBg.copy(alpha = 0.85f)

@Composable
private fun VoiceCallBottomControls(
    sessionActive: Boolean,
    muted: Boolean,
    voiceEnabled: Boolean,
    microphoneGranted: Boolean,
    mode: V3AssistantMode,
    onToggleMute: () -> Unit,
    onStart: () -> Unit,
    onHangUp: () -> Unit,
    onKeyboard: () -> Unit,
    onSendToAi: () -> Unit,
) {
    val callGreen = Color(0xFF3FBF6E)
    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            RoundIconButton(
                label = if (muted) "取消静音" else "静音",
                onClick = onToggleMute,
                enabled = sessionActive,
            )
            Box(
                Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(if (sessionActive) HangUpRed else callGreen)
                    .clickable(
                        role = Role.Button,
                        enabled = sessionActive || voiceEnabled,
                        onClick = if (sessionActive) onHangUp else onStart,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    when {
                        sessionActive -> "挂断"
                        !microphoneGranted -> "麦克风"
                        else -> "开始"
                    },
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
            }
            RoundIconButton(
                label = "键盘",
                onClick = onKeyboard,
                enabled = true,
            )
        }
        if (sessionActive && mode == V3AssistantMode.Listening) {
            TextButton(
                onClick = onSendToAi,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("发送给 AI", color = SecondaryText, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun RoundIconButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .widthIn(min = 56.dp)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(Color(0x54171C24))
                .border(0.8.dp, V3Glass.Border, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(label.take(1), color = Color.White, fontSize = 16.sp)
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = SecondaryText, fontSize = 11.sp, maxLines = 1)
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
