package com.aqaraassistant.app.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqaraassistant.app.R
import com.aqaraassistant.designsystem.V3Destination
import com.aqaraassistant.designsystem.V3Glass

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

/** Display-ready readings with locale and unit supplied by the state producer. */
data class V3RoomEnvironment(
    val temperature: String? = null,
    val humidity: String? = null,
    val airQuality: String? = null,
)

enum class V3HomeDeviceKind(val label: String) {
    AirConditioner("空调"),
    Light("灯光"),
    Curtain("窗帘"),
    Outlet("插座"),
    Other("设备"),
}

/** Null power means unknown/unsupported. A known value is only interactive if explicitly enabled. */
data class V3HomeDevice(
    val id: String,
    val kind: V3HomeDeviceKind,
    val name: String,
    val value: String? = null,
    val status: String? = null,
    val power: Boolean? = null,
    val canTogglePower: Boolean = false,
    val canOpenControls: Boolean = false,
)

private val SecondaryText = Color(0xFFDCE4E8)
private val ChipDark = Color(0x54171C24)
private val ChipLight = Color(0xFFF7F8FA)
private val ChipText = Color(0xFF20252A)
private const val MissingReading = "—"

/**
 * State-driven Home surface. Callbacks are intents: the owner decides whether to route to a
 * separate confirmation screen, and only supplies new device state after authoritative readback.
 */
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
    onOpenScenes: (() -> Unit)? = null,
) {
    val home = uiState.home
    val room = home?.rooms?.firstOrNull { it.id == home.selectedRoomId }
    val devices = room?.devices ?: home?.rooms.orEmpty().flatMap { it.devices }

    Box(
        modifier = modifier.fillMaxSize().background(V3Glass.ContrastFill),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            Modifier.widthIn(max = 520.dp).fillMaxSize().clip(RoundedCornerShape(36.dp)),
        ) {
            if (!highContrast) {
                val roomArt = painterResource(R.drawable.v3_room)
                RoomBackdrop(roomArt, Modifier.matchParentSize())
                // Blur only the backdrop, not the foreground text or controls. Both passes use
                // the same full-frame crop; clipping the second pass keeps the image aligned.
                RoomBackdrop(
                    roomArt,
                    Modifier.matchParentSize()
                        .drawWithCache {
                            val inset = 8.dp.toPx()
                            val radius = 34.dp.toPx()
                            val clip = Path().apply {
                                addRoundRect(
                                    RoundRect(inset, inset, size.width - inset, size.height - inset,
                                        CornerRadius(radius)),
                                )
                            }
                            onDrawWithContent { clipPath(clip) { this@onDrawWithContent.drawContent() } }
                        }
                        .blur(9.dp, BlurredEdgeTreatment.Unbounded),
                )
            }
            Box(Modifier.matchParentSize().padding(8.dp).homeGlass(34.dp, highContrast))

            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Column(
                    Modifier.weight(1f).fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 28.dp, end = 28.dp, top = 50.dp, bottom = 12.dp),
                ) {
                    V3Text(uiState.greeting, 30, 42)
                    val subtitle = if (home == null) {
                        "未连接家庭"
                    } else {
                        home.onlineDeviceCount?.let { "${home.name} · ${it} 台设备在线" } ?: home.name
                    }
                    V3Text(subtitle, 13, 18, color = Color(0xFFD9E2E7))
                    Spacer(Modifier.height(18.dp))
                    RoomSelector(
                        if (home == null) emptyList() else listOf(V3HomeRoom("", "全部设备")) + home.rooms,
                        room?.id ?: "", onSelectRoom, highContrast,
                    )
                    room?.environment?.let { readings ->
                        Spacer(Modifier.height(13.dp))
                        EnvironmentCard(readings, highContrast)
                    }
                    Spacer(Modifier.height(23.dp))
                    V3Text("设备", 20, 28)
                    Spacer(Modifier.height(13.dp))
                    if (devices.isEmpty()) {
                        val label = when {
                            home == null -> "连接 Aqara 后显示设备"
                            room == null -> "当前家庭暂无设备"
                            else -> "这个房间暂无设备"
                        }
                        V3Text(label, 13, 18, color = SecondaryText)
                    } else DeviceGrid(devices, toggleThumb, onToggleDevice, onOpenDevice, highContrast)
                    Spacer(Modifier.height(18.dp))
                    HomeEntry("✦   和家聊聊", highContrast) { onSelectDestination(V3Destination.Assistant) }
                    onOpenScenes?.let {
                        Spacer(Modifier.height(14.dp))
                        HomeEntry("生活场景", highContrast, it)
                    }
                }
                HomeNavigation(onSelectDestination, highContrast, Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

@Composable
private fun RoomBackdrop(painter: Painter, modifier: Modifier) {
    Box(modifier) {
        Image(
            painter, contentDescription = null,
            contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize(),
        )
        Box(Modifier.matchParentSize().background(V3Glass.RoomScrim))
    }
}

@Composable
private fun RoomSelector(
    rooms: List<V3HomeRoom>,
    selectedId: String?,
    onSelect: (String) -> Unit,
    highContrast: Boolean,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (rooms.isEmpty()) {
            Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.CenterStart) {
                V3Text("暂无房间", 12, 17, color = SecondaryText)
            }
        }
        rooms.forEach { room ->
            val selected = room.id == selectedId
            val pill = RoundedCornerShape(17.dp)
            Box(
                Modifier.widthIn(min = 88.dp, max = 150.dp).heightIn(min = 44.dp)
                    .selectable(selected, role = Role.Tab, onClick = { onSelect(room.id) })
                    .padding(vertical = 5.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    Modifier.widthIn(min = 88.dp).heightIn(min = 34.dp)
                        .background(
                            when {
                                selected -> ChipLight
                                highContrast -> V3Glass.ContrastFill
                                else -> ChipDark
                            },
                            pill,
                        )
                        .then(if (highContrast) Modifier.border(1.dp, V3Glass.OnGlass, pill) else Modifier)
                        .padding(horizontal = 13.dp, vertical = 7.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    V3Text(room.name, 12, 17, color = if (selected) ChipText else V3Glass.OnGlass,
                        maxLines = 1)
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
            V3Text(
                readings?.temperature ?: MissingReading, 45, 59,
                Modifier.weight(0.42f), maxLines = 1,
            )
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
    thumb: Painter,
    onToggleDevice: (String, Boolean) -> Unit,
    onOpenDevice: (String) -> Unit,
    highContrast: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        devices.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { device ->
                    DeviceCard(device, thumb, onToggleDevice, highContrast,
                        Modifier.weight(1f).then(if (device.canOpenControls)
                            Modifier.clickable(role = Role.Button) { onOpenDevice(device.id) } else Modifier))
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun DeviceCard(
    device: V3HomeDevice,
    thumb: Painter,
    onToggleDevice: (String, Boolean) -> Unit,
    highContrast: Boolean,
    modifier: Modifier,
) {
    Column(
        modifier.heightIn(min = 104.dp).homeGlass(V3Glass.Corner, highContrast)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        V3Text(device.name, 15, 21, maxLines = 2)
        Spacer(Modifier.height(7.dp))
        V3Text(device.kind.label, 12, 17, color = SecondaryText)
        V3Text(device.status ?: "未读取实时状态", 12, 17, color = SecondaryText, maxLines = 2)
        val power = device.power
        if (power != null) {
            DeviceSwitch(device.name, power, device.canTogglePower, thumb) {
                onToggleDevice(device.id, it)
            }
        }
    }
}

@Composable
private fun DeviceSwitch(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    thumb: Painter,
    onChange: (Boolean) -> Unit,
) {
    Box(
        Modifier.size(48.dp, 48.dp)
            .semantics { contentDescription = "$label 开关" }
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(36.dp, 20.dp)
                .background(if (checked) V3Glass.OnGlass else Color(0xFFB4BCC6), RoundedCornerShape(10.dp))
                .padding(horizontal = 4.dp, vertical = 2.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Image(thumb, contentDescription = null, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun HomeEntry(label: String, highContrast: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 65.dp).homeGlass(30.dp, highContrast)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 21.dp, end = 25.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        V3Text(label, 19, 27, Modifier.weight(1f))
        V3Text("›", 24, 33)
    }
}

@Composable
internal fun HomeNavigation(
    onSelect: (V3Destination) -> Unit,
    highContrast: Boolean,
    modifier: Modifier,
) {
    // The Home frame specifies a floating, text-only pill; the shared Material bar has
    // an icon slot and a fixed indicator. Reuse its destination model and V3 glass tokens.
    Row(
        modifier.padding(start = 48.dp, end = 48.dp)
            .widthIn(max = 294.dp).fillMaxWidth().heightIn(min = 58.dp)
            .homeGlass(29.dp, highContrast).selectableGroup(),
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
                Modifier.weight(1f).heightIn(min = 58.dp)
                    .selectable(tab == V3Destination.Home, role = Role.Tab, onClick = { onSelect(tab) })
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                V3Text(text, size, 27)
            }
        }
    }
}

internal fun Modifier.homeGlass(corner: Dp, highContrast: Boolean): Modifier {
    val shape = RoundedCornerShape(corner)
    return shadow(6.dp, shape, ambientColor = V3Glass.Shadow, spotColor = V3Glass.Shadow)
        .clip(shape)
        .background(if (highContrast) V3Glass.ContrastFill else V3Glass.Fill)
        .border(V3Glass.BorderWidth, if (highContrast) V3Glass.OnGlass else V3Glass.Border, shape)
}

@Composable
internal fun V3Text(
    value: String,
    size: Int,
    lineHeight: Int,
    modifier: Modifier = Modifier,
    color: Color = V3Glass.OnGlass,
    maxLines: Int = Int.MAX_VALUE,
) {
    Text(value, modifier, color = color, fontSize = size.sp, lineHeight = lineHeight.sp,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis, letterSpacing = 0.sp)
}
