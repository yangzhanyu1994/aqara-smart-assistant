package com.aqaraassistant.app.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.zIndex
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqaraassistant.app.R
import com.aqaraassistant.app.location.HomeLocationChip
import com.aqaraassistant.designsystem.LocalV3Glass
import com.aqaraassistant.designsystem.V3Destination
import com.aqaraassistant.designsystem.V3Glass
import com.aqaraassistant.designsystem.V3Orb
import com.aqaraassistant.designsystem.V3OrbExpression
import com.aqaraassistant.designsystem.V3OrbMode
import androidx.compose.ui.res.stringResource
import com.aqaraassistant.app.proactive.ProactiveRecommendationCard

data class V3HomeUiState(
    val greeting: String = "你好",
    val home: V3HomeSummary? = null,
)

data class V3HomeSummary(
    val name: String,
    val onlineDeviceCount: Int? = null,
    val rooms: List<V3HomeRoom> = emptyList(),
    val selectedRoomId: String? = null,
)

data class V3HomeRoom(
    val id: String,
    val name: String,
    val environment: V3RoomEnvironment? = null,
    val devices: List<V3HomeDevice> = emptyList(),
)

data class V3RoomEnvironment(
    val temperature: String? = null,
    val humidity: String? = null,
    val airQuality: String? = null,
)

enum class V3HomeDeviceKind(val label: String) {
    AirConditioner("空调"),
    Light("灯光"),
    Switch("开关"),
    Curtain("窗帘"),
    Outlet("插座"),
    Sensor("传感器"),
    Other("设备"),
}

data class V3HomeDevice(
    val id: String,
    val kind: V3HomeDeviceKind,
    val name: String,
    val stableId: String = id,
    val originalName: String = name,
    val value: String? = null,
    val status: String? = null,
    val power: Boolean? = null,
    val brightnessPercent: Int? = null,
    val colorTempKelvin: Int? = null,
    val busy: Boolean = false,
    val canTogglePower: Boolean = false,
    val canOpenControls: Boolean = false,
)

private val LitCardStart = Color(0xF5FFF9EC)
private val LitCardEnd = Color(0xEBFFE7B3)
private val LitCardBorder = Color(0xFFFFD87A)
private val LitTitleColor = Color(0xFF1D2228)
private val LitSubColor = Color(0xFF535B66)
private const val MissingReading = "—"

/** Full-screen adaptive edge-to-edge Home surface supporting Day/Night frosted glass themes. */
@Composable
fun V3HomeScreen(
    uiState: V3HomeUiState,
    toggleThumb: Painter,
    onSelectRoom: (String) -> Unit,
    onToggleDevice: (String, Boolean) -> Unit,
    onSelectDestination: (V3Destination) -> Unit,
    modifier: Modifier = Modifier,
    highContrast: Boolean = false,
    onOpenDevice: (String) -> Unit = {},
    onLongPressDevice: (String) -> Unit = onOpenDevice,
    onOpenVoiceCall: () -> Unit = { onSelectDestination(V3Destination.Assistant) },
    onStartHomeHoldToTalk: () -> Unit = {},
    onReleaseHomeHoldToTalk: () -> Unit = {},
    homeVoiceActive: Boolean = false,
    homeVoiceStatus: String? = null,
    homeVoiceTranscript: String? = null,
    onOpenScenes: (() -> Unit)? = null,
    hiddenDeviceCount: Int = 0,
    onOpenHiddenDevices: (() -> Unit)? = null,
    onReorderDevices: ((List<String>) -> Unit)? = null,
    homeLocation: HomeLocationChip = HomeLocationChip.Locating,
    onHomeLocationClick: () -> Unit = {},
    proactiveCards: List<ProactiveRecommendationCard> = emptyList(),
    onProactiveExecute: (String) -> Unit = {},
    onProactiveIgnore: (String) -> Unit = {},
    onProactiveNever: (String) -> Unit = {},
    onProactiveToAutomation: (String) -> Unit = {},
    updateBannerVersion: String? = null,
    onUpdateBannerOpen: () -> Unit = {},
    onUpdateBannerDismiss: () -> Unit = {},
) {
    val palette = LocalV3Glass.current
    val home = uiState.home
    val room = home?.rooms?.firstOrNull { it.id == home.selectedRoomId }
    val devices = room?.devices ?: home?.rooms.orEmpty().flatMap { it.devices }
    var reordering by remember(room?.id) { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize().background(palette.baseBg)) {
        if (!highContrast) {
            val roomArt = painterResource(R.drawable.v3_room)
            Image(
                roomArt,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(10.dp, BlurredEdgeTreatment.Unbounded),
            )
            Box(Modifier.fillMaxSize().background(palette.roomScrim))
        }

        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Column(
                Modifier.weight(1f).fillMaxWidth()
                    .verticalScroll(rememberScrollState(), enabled = !reordering)
                    .padding(start = 22.dp, end = 22.dp, top = 28.dp, bottom = 12.dp),
            ) {
                val locationText = when (homeLocation) {
                    HomeLocationChip.Locating -> stringResource(R.string.home_location_locating)
                    HomeLocationChip.Unauthorized -> stringResource(R.string.home_location_unauthorized)
                    HomeLocationChip.Unavailable -> null
                    is HomeLocationChip.Ready -> homeLocation.label
                }
                if (locationText != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.chipFill)
                                .clickable(role = Role.Button, onClick = onHomeLocationClick)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                locationText,
                                color = palette.secondaryText,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                V3Text(uiState.greeting, 30, 42)
                val subtitle = if (home == null) {
                    "未连接家庭"
                } else {
                    home.onlineDeviceCount?.let { "${home.name} · ${it} 台设备在线" } ?: home.name
                }
                V3Text(subtitle, 13, 18, color = palette.secondaryText)
                if (updateBannerVersion != null) {
                    Spacer(Modifier.height(10.dp))
                    HomeUpdateBanner(
                        versionName = updateBannerVersion,
                        onOpenUpdate = onUpdateBannerOpen,
                        onDismiss = onUpdateBannerDismiss,
                    )
                }
                if (proactiveCards.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    ProactiveSuggestionsSection(
                        cards = proactiveCards,
                        highContrast = highContrast,
                        onExecute = onProactiveExecute,
                        onIgnore = onProactiveIgnore,
                        onNever = onProactiveNever,
                        onToAutomation = onProactiveToAutomation,
                    )
                }
                Spacer(Modifier.height(16.dp))
                RoomSelector(
                    if (home == null) emptyList() else listOf(V3HomeRoom("", "全部设备")) + home.rooms,
                    room?.id ?: "", onSelectRoom, highContrast,
                )
                room?.environment?.let { readings ->
                    Spacer(Modifier.height(13.dp))
                    EnvironmentCard(readings, highContrast)
                }
                Spacer(Modifier.height(20.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    V3Text(if (reordering) "拖动卡片排序" else "设备", 20, 28)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (devices.size > 1 && onReorderDevices != null) {
                            Box(
                                Modifier.clip(RoundedCornerShape(12.dp))
                                    .background(if (reordering) palette.chipSelectedFill else palette.chipFill)
                                    .clickable(role = Role.Button) { reordering = !reordering }
                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                            ) {
                                V3Text(
                                    if (reordering) "完成" else "排序",
                                    12, 16,
                                    color = if (reordering) palette.chipSelectedText else palette.onGlass,
                                )
                            }
                        }
                        if (hiddenDeviceCount > 0 && onOpenHiddenDevices != null) {
                            Box(
                                Modifier.clip(RoundedCornerShape(12.dp))
                                    .background(palette.chipFill)
                                    .clickable(role = Role.Button, onClick = onOpenHiddenDevices)
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                V3Text("已隐藏 $hiddenDeviceCount", 12, 16, color = palette.secondaryText)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (devices.isEmpty()) {
                    val label = when {
                        home == null -> "连接 Aqara 后显示设备"
                        room == null -> "当前家庭暂无可显示设备"
                        else -> "这个房间暂无可显示设备"
                    }
                    V3Text(label, 13, 18, color = palette.secondaryText)
                } else {
                    DeviceGrid(
                        devices = devices,
                        reordering = reordering,
                        onQuickTap = { device -> onToggleDevice(device.id, !(device.power ?: false)) },
                        onLongPress = { device -> onLongPressDevice(device.id) },
                        onReorder = { newOrder -> onReorderDevices?.invoke(newOrder) },
                        highContrast = highContrast,
                    )
                }
                onOpenScenes?.let {
                    Spacer(Modifier.height(18.dp))
                    HomeEntry(
                        label = stringResource(R.string.hub_home_entry),
                        highContrast = highContrast,
                        semanticsLabel = stringResource(R.string.hub_home_entry_semantics),
                        onClick = it,
                    )
                }
            }
            GeminiVoiceInputBar(
                highContrast = highContrast,
                active = homeVoiceActive,
                statusLine = homeVoiceStatus,
                transcriptLine = homeVoiceTranscript,
                onTap = onOpenVoiceCall,
                onLongPressStart = onStartHomeHoldToTalk,
                onLongPressRelease = onReleaseHomeHoldToTalk,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 8.dp)
                    .navigationBarsPadding()
                    .imePadding(),
            )
            HomeNavigation(onSelectDestination, highContrast, Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun RoomSelector(
    rooms: List<V3HomeRoom>,
    selectedId: String?,
    onSelect: (String) -> Unit,
    highContrast: Boolean,
) {
    val palette = LocalV3Glass.current
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (rooms.isEmpty()) {
            Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.CenterStart) {
                V3Text("暂无房间", 12, 17, color = palette.secondaryText)
            }
        }
        rooms.forEach { room ->
            val selected = room.id == selectedId
            val pill = RoundedCornerShape(17.dp)
            Box(
                Modifier.widthIn(min = 84.dp, max = 150.dp).heightIn(min = 44.dp)
                    .selectable(selected, role = Role.Tab, onClick = { onSelect(room.id) })
                    .padding(vertical = 5.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    Modifier.widthIn(min = 84.dp).heightIn(min = 34.dp)
                        .background(
                            when {
                                selected -> palette.chipSelectedFill
                                highContrast -> V3Glass.ContrastFill
                                else -> palette.chipFill
                            },
                            pill,
                        )
                        .border(0.8.dp, if (selected) Color.Transparent else palette.cardBorder, pill)
                        .padding(horizontal = 13.dp, vertical = 7.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    V3Text(
                        room.name, 12, 17,
                        color = if (selected) palette.chipSelectedText else palette.onGlass,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun EnvironmentCard(readings: V3RoomEnvironment?, highContrast: Boolean) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = 115.dp).homeGlass(22.dp, highContrast)
            .padding(start = 16.dp, end = 16.dp, top = 13.dp, bottom = 15.dp),
    ) {
        V3Text("室内环境", 13, 18)
        Spacer(Modifier.height(5.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            V3Text(readings?.temperature ?: MissingReading, 45, 59, Modifier.weight(0.42f), maxLines = 1)
            val details = listOfNotNull(
                readings?.humidity?.let { "湿度 $it" },
                readings?.airQuality,
            ).joinToString("   ").ifEmpty { "暂无读数" }
            V3Text(details, 13, 18, Modifier.weight(0.58f))
        }
    }
}

@Composable
private fun DeviceGrid(
    devices: List<V3HomeDevice>,
    reordering: Boolean,
    onQuickTap: (V3HomeDevice) -> Unit,
    onLongPress: (V3HomeDevice) -> Unit,
    onReorder: (List<String>) -> Unit,
    highContrast: Boolean,
) {
    val boundsById = remember { mutableStateMapOf<String, Rect>() }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }

    fun moveDevice(fromIndex: Int, toIndex: Int) {
        if (fromIndex !in devices.indices || toIndex !in devices.indices || fromIndex == toIndex) return
        val ids = devices.map { it.stableId }.toMutableList()
        val moved = ids.removeAt(fromIndex)
        ids.add(toIndex, moved)
        onReorder(ids)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        devices.chunked(2).forEachIndexed { rowIdx, pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEachIndexed { colIdx, device ->
                    val index = rowIdx * 2 + colIdx
                    val isDragging = draggingId == device.stableId
                    val dragModifier = Modifier
                        .weight(1f)
                        .zIndex(if (isDragging) 10f else 0f)
                        .onGloballyPositioned { coords -> boundsById[device.stableId] = coords.boundsInRoot() }
                        .graphicsLayer {
                            if (isDragging) {
                                translationX = dragOffset.x
                                translationY = dragOffset.y
                                scaleX = 1.04f
                                scaleY = 1.04f
                            }
                        }
                        .then(
                            if (reordering) {
                                Modifier.pointerInput(device.stableId, devices) {
                                    detectDragGestures(
                                        onDragStart = {
                                            draggingId = device.stableId
                                            dragOffset = Offset.Zero
                                        },
                                        onDragEnd = {
                                            val rect = boundsById[device.stableId]
                                            if (rect != null) {
                                                val center = rect.center + dragOffset
                                                val targetEntry = boundsById.entries.firstOrNull { (id, box) ->
                                                    id != device.stableId && box.contains(center)
                                                }
                                                if (targetEntry != null) {
                                                    val targetIdx = devices.indexOfFirst { it.stableId == targetEntry.key }
                                                    if (targetIdx >= 0) moveDevice(index, targetIdx)
                                                }
                                            }
                                            draggingId = null
                                            dragOffset = Offset.Zero
                                        },
                                        onDragCancel = {
                                            draggingId = null
                                            dragOffset = Offset.Zero
                                        },
                                        onDrag = { change, amount ->
                                            change.consume()
                                            dragOffset += amount
                                        },
                                    )
                                }
                            } else Modifier,
                        )
                    DeviceCard(
                        device = device,
                        reordering = reordering,
                        isDragging = isDragging,
                        canMovePrev = index > 0,
                        canMoveNext = index < devices.lastIndex,
                        onMovePrev = { moveDevice(index, index - 1) },
                        onMoveNext = { moveDevice(index, index + 1) },
                        highContrast = highContrast,
                        onClick = { if (!reordering) onQuickTap(device) },
                        onLongClick = { if (!reordering) onLongPress(device) },
                        modifier = dragModifier,
                    )
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DeviceCard(
    device: V3HomeDevice,
    reordering: Boolean,
    isDragging: Boolean,
    canMovePrev: Boolean,
    canMoveNext: Boolean,
    onMovePrev: () -> Unit,
    onMoveNext: () -> Unit,
    highContrast: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier,
) {
    val palette = LocalV3Glass.current
    val isLit = device.power == true
    val isDim = device.power == false
    val shape = RoundedCornerShape(V3Glass.Corner)
    val cardModifier = when {
        highContrast -> modifier.heightIn(min = 112.dp).homeGlass(V3Glass.Corner, true)
        isLit -> modifier.heightIn(min = 112.dp)
            .shadow(if (isDragging) 14.dp else 8.dp, shape, ambientColor = Color(0x55FFD479), spotColor = Color(0x77FFD479))
            .clip(shape)
            .background(Brush.linearGradient(listOf(LitCardStart, LitCardEnd)))
            .border(if (reordering) 1.6.dp else 1.2.dp, if (reordering) Color(0xFF38BDF8) else LitCardBorder, shape)
        isDim -> modifier.heightIn(min = 112.dp)
            .clip(shape)
            .background(palette.dimCardFill)
            .border(if (reordering) 1.5.dp else V3Glass.BorderWidth, if (reordering) Color(0xFF38BDF8) else palette.dimCardBorder, shape)
        else -> modifier.heightIn(min = 112.dp).homeGlass(V3Glass.Corner, false)
            .then(if (reordering) Modifier.border(1.5.dp, Color(0xFF38BDF8), shape) else Modifier)
    }

    val titleColor = if (isLit && !highContrast) LitTitleColor else if (isDim && !highContrast) palette.dimTitle else palette.onGlass
    val subColor = if (isLit && !highContrast) LitSubColor else if (isDim && !highContrast) palette.dimSub else palette.secondaryText
    val indicatorColor = when {
        device.busy -> Color(0xFF38BDF8)
        isLit -> Color(0xFFFFA800)
        isDim -> Color(0xFF6B7785)
        else -> palette.secondaryText.copy(alpha = 0.5f)
    }
    val detailLine = when {
        device.busy -> "刷新中…"
        isLit -> buildList {
            add("已开启")
            device.brightnessPercent?.let { add("$it%") }
            device.colorTempKelvin?.let { add("${it}K") }
        }.joinToString(" · ")
        isDim -> "已关闭"
        else -> device.status ?: if (device.canTogglePower) "点击开关" else "点击刷新状态"
    }

    Column(
        cardModifier
            .then(
                if (!reordering) {
                    Modifier.combinedClickable(
                        enabled = !device.busy,
                        onClickLabel = if (device.canTogglePower) "开关 ${device.name}" else "刷新 ${device.name}",
                        onLongClickLabel = "调节或管理 ${device.name}",
                        onClick = onClick,
                        onLongClick = onLongClick,
                    )
                } else Modifier,
            )
            .semantics { contentDescription = "${device.name}，$detailLine" }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            V3Text(device.kind.label, 12, 16, color = subColor)
            if (reordering) {
                V3Text("⋮⋮", 14, 16, color = Color(0xFF38BDF8))
            } else {
                Box(Modifier.size(10.dp).clip(CircleShape).background(indicatorColor))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = device.name,
            color = titleColor,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = if (isLit) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        if (reordering) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                V3Text(
                    "← 前移", 11, 16,
                    modifier = Modifier.clickable(enabled = canMovePrev, onClick = onMovePrev),
                    color = if (canMovePrev) Color(0xFF38BDF8) else subColor.copy(alpha = 0.35f),
                )
                V3Text(
                    "后移 →", 11, 16,
                    modifier = Modifier.clickable(enabled = canMoveNext, onClick = onMoveNext),
                    color = if (canMoveNext) Color(0xFF38BDF8) else subColor.copy(alpha = 0.35f),
                )
            }
        } else {
            V3Text(detailLine, 12, 16, color = subColor, maxLines = 2)
        }
    }
}

@Composable
private fun GeminiVoiceInputBar(
    highContrast: Boolean,
    active: Boolean,
    statusLine: String?,
    transcriptLine: String?,
    onTap: () -> Unit,
    onLongPressStart: () -> Unit,
    onLongPressRelease: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalV3Glass.current
    val latestTap by rememberUpdatedState(onTap)
    val latestHoldStart by rememberUpdatedState(onLongPressStart)
    val latestHoldRelease by rememberUpdatedState(onLongPressRelease)
    val latestActive by rememberUpdatedState(active)
    // Pure draw-phase 60/120fps continuous angle with smooth velocity ramp (zero recomposition, zero phase snap!)
    val angleState = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var lastNanos = withFrameNanos { it }
        var currentSpeed = 42f
        while (true) {
            withFrameNanos { now ->
                val dt = ((now - lastNanos).coerceIn(0L, 64_000_000L)) / 1_000_000_000f
                lastNanos = now
                val targetSpeed = if (latestActive) 280f else 42f
                currentSpeed += (targetSpeed - currentSpeed) * (dt * 6f).coerceAtMost(1f)
                angleState.floatValue = (angleState.floatValue + currentSpeed * dt) % 360f
            }
        }
    }
    val shape = RoundedCornerShape(28.dp)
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
    val badgeBrush = remember {
        Brush.linearGradient(listOf(Color(0xFF4285F4), Color(0xFF9B72CB), Color(0xFF38BDF8)))
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 66.dp)
            .shadow(if (active) 16.dp else 8.dp, shape, ambientColor = Color(0x554285F4), spotColor = Color(0x669B72CB))
            .clip(shape)
            .background(if (highContrast) V3Glass.ContrastFill else palette.cardFill)
            .drawWithContent {
                drawContent()
                val cornerPx = 28.dp.toPx()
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
            .semantics { contentDescription = "和家聊聊" }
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
                        latestTap()
                    }
                }
            }
            .padding(start = 18.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            V3Text("✦", 20, 24, color = if (active) Color(0xFF4EEBFF) else Color(0xFF60A5FA))
            Column(Modifier.weight(1f)) {
                V3Text(
                    transcriptLine?.takeIf { it.isNotBlank() }
                        ?: statusLine?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.home_voice_hint),
                    14, 20,
                    color = palette.onGlass,
                    maxLines = 2,
                )
                V3Text(
                    if (active) stringResource(R.string.home_voice_active) else stringResource(R.string.home_voice_sub),
                    11, 15,
                    color = if (active) Color(0xFF38BDF8) else palette.secondaryText,
                    maxLines = 1,
                )
            }
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(badgeBrush),
                contentAlignment = Alignment.Center,
            ) {
                V3Orb(
                    mode = V3OrbMode.Animated,
                    expression = if (active) V3OrbExpression.Listening else V3OrbExpression.Idle,
                    size = 32.dp,
                )
            }
        }
    }
}

@Composable
private fun ProactiveSuggestionsSection(
    cards: List<ProactiveRecommendationCard>,
    highContrast: Boolean,
    onExecute: (String) -> Unit,
    onIgnore: (String) -> Unit,
    onNever: (String) -> Unit,
    onToAutomation: (String) -> Unit,
) {
    val palette = LocalV3Glass.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        V3Text(stringResource(R.string.proactive_home_title), 16, 22)
        cards.take(3).forEach { card ->
            Column(
                Modifier.fillMaxWidth().homeGlass(20.dp, highContrast).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                V3Text(card.title, 15, 20)
                V3Text(card.body, 12, 18, color = palette.secondaryText, maxLines = 4)
                V3Text(
                    stringResource(R.string.proactive_confidence_label, card.confidencePercent),
                    11,
                    14,
                    color = palette.secondaryText,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProactiveChip(stringResource(R.string.proactive_action_execute), highContrast) { onExecute(card.id) }
                    ProactiveChip(stringResource(R.string.proactive_action_ignore), highContrast) { onIgnore(card.id) }
                    ProactiveChip(stringResource(R.string.proactive_action_never), highContrast) { onNever(card.id) }
                }
                ProactiveChip(stringResource(R.string.proactive_action_to_automation), highContrast) {
                    onToAutomation(card.id)
                }
            }
        }
    }
}

@Composable
private fun ProactiveChip(label: String, highContrast: Boolean, onClick: () -> Unit) {
    val palette = LocalV3Glass.current
    Box(
        Modifier.clip(RoundedCornerShape(12.dp))
            .background(if (highContrast) palette.chipSelectedFill else palette.chipFill)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        V3Text(label, 12, 16, color = palette.onGlass, maxLines = 1)
    }
}

@Composable
private fun HomeEntry(
    label: String,
    highContrast: Boolean,
    semanticsLabel: String? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).homeGlass(26.dp, highContrast)
            .then(if (semanticsLabel != null) Modifier.semantics { contentDescription = semanticsLabel } else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 20.dp, end = 22.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        V3Text(label, 18, 25, Modifier.weight(1f))
        V3Text("›", 24, 30)
    }
}

@Composable
internal fun HomeNavigation(
    onSelect: (V3Destination) -> Unit,
    highContrast: Boolean,
    modifier: Modifier,
) {
    Row(
        modifier.padding(horizontal = 22.dp, vertical = 8.dp)
            .fillMaxWidth().heightIn(min = 56.dp)
            .homeGlass(28.dp, highContrast).selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        V3Destination.entries.forEach { tab ->
            val text = when (tab) {
                V3Destination.Home -> "家"
                V3Destination.Assistant -> "AI"
                V3Destination.Profile -> "我的"
            }
            val size = when (tab) {
                V3Destination.Home -> 17
                V3Destination.Assistant -> 19
                V3Destination.Profile -> 16
            }
            Box(
                Modifier.weight(1f).heightIn(min = 56.dp)
                    .selectable(tab == V3Destination.Home, role = Role.Tab, onClick = { onSelect(tab) })
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                V3Text(text, size, 26)
            }
        }
    }
}

@Composable
internal fun Modifier.homeGlass(corner: Dp, highContrast: Boolean): Modifier {
    val palette = LocalV3Glass.current
    val shape = RoundedCornerShape(corner)
    return shadow(6.dp, shape, ambientColor = palette.shadow, spotColor = palette.shadow)
        .clip(shape)
        .background(if (highContrast) V3Glass.ContrastFill else palette.cardFill)
        .border(V3Glass.BorderWidth, if (highContrast) V3Glass.OnGlass else palette.cardBorder, shape)
}

@Composable
internal fun V3Text(
    value: String,
    size: Int,
    lineHeight: Int,
    modifier: Modifier = Modifier,
    color: Color = LocalV3Glass.current.onGlass,
    maxLines: Int = Int.MAX_VALUE,
) {
    Text(
        value, modifier, color = color, fontSize = size.sp, lineHeight = lineHeight.sp,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis, letterSpacing = 0.sp,
    )
}
