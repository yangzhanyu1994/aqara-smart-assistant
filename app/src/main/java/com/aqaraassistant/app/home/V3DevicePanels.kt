package com.aqaraassistant.app.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqaraassistant.designsystem.V3Destination
import com.aqaraassistant.designsystem.V3Glass
import java.text.NumberFormat
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

data class V3ThermostatAssets(
    val background: Painter? = null,
    val ring: Painter? = null,
    val activeTick: Painter? = null,
    val inactiveTick: Painter? = null,
)

data class V3LightAssets(
    val background: Painter? = null,
    val lamp: Painter? = null,
    val brightnessThumb: Painter? = null,
    val spectrumThumb: Painter? = null,
)

data class V3PanelRoom(val id: String, val name: String)

enum class V3HvacMode(val label: String) {
    Cool("制冷"), Auto("自动"), Dry("除湿"), Fan("送风")
}

data class V3TemperatureBounds(val minimumC: Float, val maximumC: Float, val stepC: Float)

data class V3ThermostatState(
    val rooms: List<V3PanelRoom> = emptyList(),
    val selectedRoomId: String? = null,
    val indoorTemperatureC: Float? = null,
    val targetTemperatureC: Float? = null,
    val status: String? = null,
    val activeMode: V3HvacMode? = null,
    val schedule: String? = null,
    // Populate capabilities only when authorized and currently reachable.
    val authorizedBounds: V3TemperatureBounds? = null,
    val authorizedModes: Set<V3HvacMode> = emptySet(),
)

data class V3LightState(
    val roomName: String? = null,
    val name: String? = null,
    val brightnessPercent: Int? = null,
    /** Normalized position in the Figma spectrum; device adapters own color-space conversion. */
    val spectrumPosition: Float? = null,
    val schedule: String? = null,
    val canSetBrightness: Boolean = false,
    val canSetSpectrum: Boolean = false,
)

enum class V3CurtainAction(val label: String) {
    Close("关闭"), Pause("暂停"), Open("打开")
}

data class V3CurtainState(
    val name: String? = null,
    val online: Boolean? = null,
    val openingPercent: Int? = null,
    val authorizedActions: Set<V3CurtainAction> = emptySet(),
)

private const val Unknown = "—"
private val PanelSecondary = Color(0xFFD4E0E7)
private val HvacStatus = Color(0xFFC5E9F4)
private val PanelSpectrum = listOf(
    Color(0xFFFF7355), Color(0xFFFFD84A), Color(0xFF68EF85),
    Color(0xFF48DDFD), Color(0xFF8978FF), Color(0xFFF06AB7),
)

/** All commands are intents. Only the caller can authorize, execute, and read back device state. */
@Composable
fun V3ThermostatPanel(
    assets: V3ThermostatAssets,
    onBack: () -> Unit,
    onNavigate: (V3Destination) -> Unit,
    state: V3ThermostatState = V3ThermostatState(),
    onSelectRoom: ((String) -> Unit)? = null,
    onSetTemperatureC: ((Float) -> Unit)? = null,
    onSetMode: ((V3HvacMode) -> Unit)? = null,
    modifier: Modifier = Modifier,
    highContrast: Boolean = false,
) {
    val target = state.targetTemperatureC?.takeIf { it.isFinite() }
    val bounds = state.authorizedBounds?.takeIf {
        it.minimumC.isFinite() && it.maximumC.isFinite() &&
            it.minimumC < it.maximumC && it.stepC.isFinite() && it.stepC > 0f
    }
    val decrease = target?.let { current ->
        bounds?.let { if (current > it.minimumC && current <= it.maximumC) (current - it.stepC).coerceAtLeast(it.minimumC) else null }
    }
    val increase = target?.let { current ->
        bounds?.let { if (current < it.maximumC && current >= it.minimumC) (current + it.stepC).coerceAtMost(it.maximumC) else null }
    }
    val room = state.rooms.firstOrNull { it.id == state.selectedRoomId }
    PanelFrame(assets.background, 0.33f, highContrast, onNavigate, modifier) {
        PanelBack(room?.name ?: "返回", onBack)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        ) {
            if (state.rooms.isEmpty()) {
                Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                    PanelText("暂无房间", 12, 18, color = PanelSecondary)
                }
            }
            state.rooms.forEach { option ->
                val selected = option.id == state.selectedRoomId
                Box(
                    Modifier.widthIn(min = 88.dp, max = 170.dp).heightIn(min = 48.dp)
                        .selectable(
                            selected = selected, enabled = onSelectRoom != null, role = Role.Tab,
                            onClick = { onSelectRoom?.invoke(option.id) },
                        ),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(
                        Modifier.widthIn(min = 88.dp).heightIn(min = 34.dp)
                            .background(
                                if (selected) Color(0xFFF7F8FA) else Color(0x54171C24),
                                RoundedCornerShape(17.dp),
                            ).padding(horizontal = 13.dp, vertical = 7.dp),
                    ) {
                        PanelText(option.name, 12, 18, color = if (selected) Color(0xFF20252A) else Color.White)
                    }
                }
            }
        }
        Spacer(Modifier.height(25.dp))
        PanelText(
            state.indoorTemperatureC?.takeIf { it.isFinite() }?.let { "室内温度 " + formatC(it) } ?: "室内温度",
            20, 26, Modifier.align(Alignment.CenterHorizontally),
        )
        Spacer(Modifier.height(23.dp))
        BoxWithConstraints(
            Modifier.align(Alignment.CenterHorizontally).widthIn(max = 270.dp)
                .fillMaxWidth().aspectRatio(270f / 252f),
        ) {
            val scale = maxWidth.value / 270f
            fun scaled(dp: Float): Dp = (scale * dp).dp
            // Exact ticks: x/y relative to design layer origin (60, 224). The dial is decorative.
            ThermostatTickCenters.forEachIndexed { index, (x, y) ->
                val painter = if (index < 25) assets.activeTick else assets.inactiveTick
                if (painter != null) {
                    Image(painter, null, Modifier.offset(scaled(x - 2f), scaled(y - 2f)).size(scaled(4f)))
                }
            }
            if (assets.ring != null) {
                Image(assets.ring, null, Modifier.offset(scaled(18f), scaled(18f)).size(scaled(234f)))
            }
            Column(
                Modifier.align(Alignment.Center).offset(y = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PanelText("设定温度", 13, 18)
                PanelText(target?.let(::formatC) ?: Unknown, 62, 82, maxLines = 1)
                PanelText(state.status ?: "状态未知", 13, 18, color = HvacStatus, maxLines = 1)
            }
            Box(Modifier.offset(x = scaled(28f), y = scaled(117f))) {
                PanelAction("−", onSetTemperatureC != null && decrease != null, 24, "降低设定温度") {
                    decrease?.let { onSetTemperatureC?.invoke(it) }
                }
            }
            Box(Modifier.offset(x = scaled(192f), y = scaled(117f))) {
                PanelAction("+", onSetTemperatureC != null && increase != null, 24, "提高设定温度") {
                    increase?.let { onSetTemperatureC?.invoke(it) }
                }
            }
        }
        Spacer(Modifier.height(56.dp))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 82.dp).panelGlass(22.dp, highContrast)
                .padding(horizontal = 10.dp).selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            V3HvacMode.entries.forEach { mode ->
                val enabled = mode in state.authorizedModes && onSetMode != null
                val selected = mode == state.activeMode
                Box(
                    Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .selectable(selected, enabled, role = Role.RadioButton, onClick = { onSetMode?.invoke(mode) })
                        .padding(horizontal = 5.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    PanelText(mode.label, 15, 21, color = if (selected) HvacStatus else actionColor(enabled))
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        PanelSchedule(state.schedule, 100.dp, highContrast)
    }
}

@Composable
internal fun V3LightPowerPanel(
    background: Painter,
    name: String,
    room: String,
    reading: String,
    hint: String?,
    action: String,
    onAction: (() -> Unit)?,
    onBack: () -> Unit,
    onNavigate: (V3Destination) -> Unit,
    powerOn: Boolean? = null,
    brightnessPercent: Int? = null,
    colorTempKelvin: Int? = null,
    busy: Boolean = false,
    onSetBrightness: ((Int) -> Unit)? = null,
    onSetColorTemp: ((Int) -> Unit)? = null,
    onSetColor: ((hex: String, colorName: String) -> Unit)? = null,
    onRename: (() -> Unit)? = null,
    onHide: (() -> Unit)? = null,
) {
    val palette = com.aqaraassistant.designsystem.LocalV3Glass.current
    var localBrightness by remember(name, brightnessPercent) {
        mutableStateOf((brightnessPercent ?: 80).coerceIn(1, 100).toFloat())
    }
    var localKelvin by remember(name, colorTempKelvin) {
        mutableStateOf((colorTempKelvin ?: 4000).coerceIn(2700, 6500).toFloat())
    }
    var localHue by remember(name) { mutableStateOf(0.55f) }
    val presetColors = remember {
        listOf(
            Triple("红", "#FF3B30", "red") to Color(0xFFFF3B30),
            Triple("橙", "#FF9500", "orange") to Color(0xFFFF9500),
            Triple("黄", "#FFCC00", "yellow") to Color(0xFFFFCC00),
            Triple("绿", "#34C759", "green") to Color(0xFF34C759),
            Triple("青", "#00C7BE", "cyan") to Color(0xFF00C7BE),
            Triple("蓝", "#007AFF", "blue") to Color(0xFF007AFF),
            Triple("紫", "#AF52DE", "purple") to Color(0xFFAF52DE),
            Triple("粉", "#FF2D55", "pink") to Color(0xFFFF2D55),
            Triple("白", "#FFFFFF", "white") to Color(0xFFFFFFFF),
        )
    }
    PanelFrame(background, 0.33f, false, onNavigate, Modifier) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PanelBack(room, onBack)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onRename != null) {
                    Box(
                        Modifier.clip(RoundedCornerShape(14.dp))
                            .background(palette.chipFill)
                            .clickable(role = Role.Button, onClick = onRename)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) { PanelText("改名", 13, 18, color = palette.onGlass) }
                }
                if (onHide != null) {
                    Box(
                        Modifier.clip(RoundedCornerShape(14.dp))
                            .background(palette.chipFill)
                            .clickable(role = Role.Button, onClick = onHide)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) { PanelText("隐藏", 13, 18, color = Color(0xFFEF4444)) }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        PanelText(name, 26, 34, color = palette.onGlass)
        Spacer(Modifier.height(6.dp))
        PanelText(reading, 14, 20, color = palette.secondaryText)
        hint?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(6.dp))
            PanelText(it, 13, 19, color = if (palette.isDark) HvacStatus else Color(0xFF0E6B4C))
        }
        Spacer(Modifier.height(18.dp))
        val lit = powerOn == true
        val powerShape = RoundedCornerShape(22.dp)
        Box(
            Modifier.fillMaxWidth().heightIn(min = 64.dp)
                .clip(powerShape)
                .background(if (lit) Color(0xEBFFF6E2) else palette.cardFill)
                .border(1.dp, if (lit) Color(0xFFFFE29A) else palette.cardBorder, powerShape)
                .clickable(enabled = !busy && onAction != null, role = Role.Button) { onAction?.invoke() }
                .padding(horizontal = 20.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            PanelText(
                if (busy) "正在同步…" else action,
                17, 23,
                color = if (lit) Color(0xFF1D2228) else palette.onGlass,
            )
        }
        Spacer(Modifier.height(18.dp))
        Column(
            Modifier.fillMaxWidth().panelGlass(22.dp, false)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                PanelText("亮度", 15, 21, color = palette.onGlass)
                PanelText("${localBrightness.roundToInt()}%", 15, 21, color = if (palette.isDark) HvacStatus else Color(0xFF2563EB))
            }
            androidx.compose.material3.Slider(
                value = localBrightness,
                onValueChange = { localBrightness = it },
                valueRange = 1f..100f,
                enabled = !busy && onSetBrightness != null,
                onValueChangeFinished = {
                    onSetBrightness?.invoke(localBrightness.roundToInt().coerceIn(1, 100))
                },
                colors = androidx.compose.material3.SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color(0xFFFFD166),
                    inactiveTrackColor = palette.cardBorder,
                ),
            )
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                PanelText("色温", 15, 21, color = palette.onGlass)
                PanelText("${localKelvin.roundToInt()}K", 15, 21, color = if (palette.isDark) HvacStatus else Color(0xFF2563EB))
            }
            Box(
                Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFFFFA94D), Color(0xFFFFF4DC), Color(0xFFCDE9FF)),
                        ),
                    ),
            )
            androidx.compose.material3.Slider(
                value = localKelvin,
                onValueChange = { localKelvin = it },
                valueRange = 2700f..6500f,
                enabled = !busy && onSetColorTemp != null,
                onValueChangeFinished = {
                    val snapped = ((localKelvin / 100f).roundToInt() * 100).coerceIn(2700, 6500)
                    localKelvin = snapped.toFloat()
                    onSetColorTemp?.invoke(snapped)
                },
                colors = androidx.compose.material3.SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = palette.onGlass.copy(alpha = 0.7f),
                    inactiveTrackColor = palette.cardBorder,
                ),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                PanelText("2700K 暖光", 12, 16, color = palette.secondaryText)
                PanelText("6500K 冷白", 12, 16, color = palette.secondaryText)
            }

            if (onSetColor != null) {
                Spacer(Modifier.height(8.dp))
                PanelText("颜色调节（彩光 / 灯带）", 15, 21, color = palette.onGlass)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    presetColors.forEach { (meta, swatchColor) ->
                        val (label, hex, aqaraName) = meta
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !busy, role = Role.Button) {
                                    onSetColor(hex, aqaraName)
                                }
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                        ) {
                            Box(
                                Modifier.size(34.dp)
                                    .clip(androidx.compose.foundation.shape.CircleShape)
                                    .background(swatchColor)
                                    .border(1.5.dp, palette.cardBorder, androidx.compose.foundation.shape.CircleShape),
                            )
                            PanelText(label, 11, 14, color = palette.secondaryText)
                        }
                    }
                }
                Box(
                    Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp))
                        .background(Brush.horizontalGradient(PanelSpectrum)),
                )
                androidx.compose.material3.Slider(
                    value = localHue,
                    onValueChange = { localHue = it },
                    valueRange = 0f..1f,
                    enabled = !busy,
                    onValueChangeFinished = {
                        val (hex, colorName) = hueFractionToHexAndName(localHue)
                        onSetColor(hex, colorName)
                    },
                    colors = androidx.compose.material3.SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.Transparent,
                        inactiveTrackColor = Color.Transparent,
                    ),
                )
            }
        }
    }
}

private fun hueFractionToHexAndName(fraction: Float): Pair<String, String> {
    val h = (fraction.coerceIn(0f, 1f) * 360f) % 360f
    val rgb = android.graphics.Color.HSVToColor(floatArrayOf(h, 0.92f, 1.0f))
    val hex = String.format("#%06X", 0xFFFFFF and rgb)
    val name = when {
        h < 20f || h >= 335f -> "red"
        h < 45f -> "orange"
        h < 72f -> "yellow"
        h < 160f -> "green"
        h < 200f -> "cyan"
        h < 260f -> "blue"
        h < 305f -> "purple"
        else -> "pink"
    }
    return hex to name
}

@Composable
fun V3LightPanel(
    assets: V3LightAssets,
    onBack: () -> Unit,
    onNavigate: (V3Destination) -> Unit,
    state: V3LightState = V3LightState(),
    onSetBrightnessPercent: ((Int) -> Unit)? = null,
    onSetSpectrumPosition: ((Float) -> Unit)? = null,
    modifier: Modifier = Modifier,
    highContrast: Boolean = false,
) {
    val level = state.brightnessPercent?.takeIf { it in 0..100 }
    val hue = state.spectrumPosition?.takeIf { it in 0f..1f }
    PanelFrame(assets.background, 0.33f, highContrast, onNavigate, modifier) {
        PanelBack(state.roomName ?: "返回", onBack)
        Spacer(Modifier.height(20.dp))
        PanelText(state.name ?: "智能灯光", 24, 33, Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier.align(Alignment.CenterHorizontally).widthIn(max = 262.dp)
                .fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(26.dp)),
        ) {
            if (assets.lamp != null) {
                Image(assets.lamp, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            }
        }
        Spacer(Modifier.height(21.dp))
        Column(
            Modifier.fillMaxWidth().heightIn(min = 185.dp).panelGlass(22.dp, highContrast)
                .padding(start = 20.dp, top = 15.dp, end = 20.dp, bottom = 12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                PanelText("亮度", 15, 21)
                PanelText(level?.let { "$it%" } ?: Unknown, 15, 21, Modifier.padding(end = 8.dp))
            }
            PanelSlider(
                label = "亮度",
                reading = level?.div(100f),
                enabled = state.canSetBrightness && onSetBrightnessPercent != null,
                thumb = assets.brightnessThumb,
                onCommit = { onSetBrightnessPercent?.invoke((it * 100f).roundToInt()) },
            )
            Spacer(Modifier.height(16.dp))
            PanelText("光谱", 15, 21)
            PanelSlider(
                label = "光谱",
                reading = hue,
                enabled = state.canSetSpectrum && onSetSpectrumPosition != null,
                thumb = assets.spectrumThumb,
                spectrum = true,
                onCommit = { onSetSpectrumPosition?.invoke(it) },
            )
        }
        Spacer(Modifier.height(18.dp))
        PanelSchedule(state.schedule, 87.dp, highContrast)
    }
}

@Composable
fun V3CurtainPanel(
    background: Painter?,
    onBack: () -> Unit,
    onNavigate: (V3Destination) -> Unit,
    state: V3CurtainState = V3CurtainState(),
    onAction: ((V3CurtainAction) -> Unit)? = null,
    modifier: Modifier = Modifier,
    highContrast: Boolean = false,
) {
    val opening = state.openingPercent?.takeIf { it in 0..100 }
    PanelFrame(background, 0.47f, highContrast, onNavigate, modifier) {
        PanelBack("返回", onBack)
        Spacer(Modifier.height(10.dp))
        PanelText(state.name ?: "窗帘", 30, 39)
        val status = when (state.online) {
            true -> "在线"
            false -> "离线"
            null -> "状态未知"
        }
        PanelText(opening?.let { "$status · 开合 $it%" } ?: status, 13, 20, color = PanelSecondary)
        Spacer(Modifier.height(35.dp))
        Box(
            Modifier.fillMaxWidth().height(300.dp).panelGlass(30.dp, highContrast)
                .padding(start = 21.dp, end = 21.dp, top = 22.dp, bottom = 28.dp),
        ) {
            CurtainIllustration(opening)
        }
        Spacer(Modifier.height(20.dp))
        PanelText(opening?.let { "$it%" } ?: Unknown, 54, 72, Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 66.dp).panelGlass(22.dp, highContrast)
                .padding(start = 19.dp),
            horizontalArrangement = Arrangement.spacedBy(30.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            V3CurtainAction.entries.forEach { action ->
                PanelAction(action.label, state.online == true && action in state.authorizedActions && onAction != null, 16) {
                    onAction?.invoke(action)
                }
            }
        }
    }
}

@Composable
private fun CurtainIllustration(openingPercent: Int?) {
    BoxWithConstraints(
        Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(Color(0x54B7C7D9)),
    ) {
        // Decorative 18-fold drape, following the reference at 60%. Unknown omits the
        // folds entirely rather than implying a current position.
        if (openingPercent != null) {
            val unit = maxWidth / 292f
            val gap = 26f * (openingPercent / 60f)
            val fold = (292f - gap) / 2f
            val pitch = fold / 8.8f
            repeat(18) { index ->
                val side = index / 9
                val n = index % 9
                Box(
                    Modifier.offset(x = unit * (n * pitch + if (side == 0) 0f else fold + gap))
                        .width(unit * (pitch * 0.8f)).fillMaxHeight()
                        .background(
                            if (n % 2 == 0) Color(0xCC8899AA) else Color(0xABD8DFE9),
                            RoundedCornerShape(5.dp),
                        ),
                )
            }
        }
    }
}

@Composable
private fun PanelFrame(
    background: Painter?,
    scrim: Float,
    highContrast: Boolean,
    onNavigate: (V3Destination) -> Unit,
    modifier: Modifier,
    body: @Composable ColumnScope.() -> Unit,
) {
    val palette = com.aqaraassistant.designsystem.LocalV3Glass.current
    Box(modifier.fillMaxSize().background(palette.baseBg)) {
        if (background != null && !highContrast) {
            Image(
                background, null,
                Modifier.fillMaxSize().blur(10.dp, BlurredEdgeTreatment.Unbounded),
                contentScale = ContentScale.Crop,
            )
            Box(Modifier.fillMaxSize().background(palette.roomScrim))
        }
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets(bottom = 16.dp)))) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 12.dp),
                content = body,
            )
            PanelNavigation(
                onNavigate, highContrast,
                Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

@Composable
private fun PanelBackdrop(background: Painter, scrim: Float, modifier: Modifier) {
    Box(modifier) {
        Image(background, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        Box(Modifier.matchParentSize().background(Color(0xFF10151B).copy(alpha = scrim)))
    }
}

@Composable
private fun PanelNavigation(onNavigate: (V3Destination) -> Unit, highContrast: Boolean, modifier: Modifier) {
    Row(
        modifier.padding(horizontal = 48.dp).widthIn(max = 294.dp).fillMaxWidth()
            .heightIn(min = 58.dp).panelGlass(29.dp, highContrast).selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        V3Destination.entries.forEach { destination ->
            val (label, size) = when (destination) {
                V3Destination.Home -> "家" to 17
                V3Destination.Assistant -> "AI" to 19
                V3Destination.Profile -> "我的" to 16
            }
            Box(
                Modifier.weight(1f).heightIn(min = 58.dp)
                    .selectable(destination == V3Destination.Home, role = Role.Tab) { onNavigate(destination) },
                contentAlignment = Alignment.Center,
            ) { PanelText(label, size, 27) }
        }
    }
}

@Composable
private fun PanelBack(label: String, onBack: () -> Unit) {
    Box(
        Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onBack),
        contentAlignment = Alignment.CenterStart,
    ) { PanelText("‹  $label", 15, 22) }
}

@Composable
private fun PanelAction(
    label: String,
    enabled: Boolean,
    textSize: Int,
    accessibleName: String? = null,
    onClick: () -> Unit,
) {
    Box(
        Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .then(if (accessibleName == null) Modifier else Modifier.semantics { contentDescription = accessibleName })
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { PanelText(label, textSize, textSize + 7, color = actionColor(enabled)) }
}

@Composable
private fun PanelSchedule(schedule: String?, height: Dp, highContrast: Boolean) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = height).panelGlass(22.dp, highContrast)
            .padding(start = 18.dp, end = 18.dp, top = 13.dp, bottom = 14.dp),
    ) {
        PanelText("定时", 16, 24)
        Spacer(Modifier.height(if (height > 90.dp) 10.dp else 8.dp))
        PanelText(schedule ?: Unknown, if (height > 90.dp) 17 else 15, 24)
    }
}

@Composable
private fun PanelSlider(
    label: String,
    reading: Float?,
    enabled: Boolean,
    thumb: Painter?,
    spectrum: Boolean = false,
    onCommit: (Float) -> Unit,
) {
    val interactive = enabled && reading != null
    val commit by rememberUpdatedState(onCommit)
    val authoritativeReading by rememberUpdatedState(reading)
    var preview by remember { mutableStateOf<Float?>(null) }
    val position = if (interactive) preview ?: reading else reading
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(48.dp).semantics {
            contentDescription = label
            if (reading == null) stateDescription = "暂无读数"
            else progressBarRangeInfo = ProgressBarRangeInfo(reading, 0f..1f)
            if (!interactive) disabled()
            else setProgress { requested ->
                if (!requested.isFinite()) false
                else {
                    commit(requested.coerceIn(0f, 1f))
                    true
                }
            }
        }.then(
            if (!interactive) Modifier else Modifier.pointerInput(Unit) {
                awaitEachGesture {
                    val first = awaitFirstDown()
                    fun fraction(x: Float) = (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    first.consume()
                    preview = fraction(first.position.x)
                    val firstId = first.id
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == firstId } ?: break
                            if (change.isConsumed) break
                            val next = fraction(change.position.x)
                            change.consume()
                            if (!change.pressed) {
                                if (authoritativeReading != next) commit(next)
                                break
                            }
                            preview = next
                        }
                    } finally {
                        preview = null
                    }
                }
            },
        ),
    ) {
        val trackHeight = if (spectrum) 10.dp else 8.dp
        val trackShape = RoundedCornerShape(trackHeight / 2f)
        Box(
            Modifier.align(Alignment.Center).fillMaxWidth().height(trackHeight)
                .background(
                    if (spectrum) Brush.horizontalGradient(PanelSpectrum)
                    else Brush.horizontalGradient(listOf(Color(0x40FFFFFF), Color(0x40FFFFFF))),
                    trackShape,
                ),
        )
        if (position != null) {
            if (!spectrum && position > 0f) {
                Box(
                    Modifier.align(Alignment.CenterStart).width(maxWidth * position).height(trackHeight)
                        .background(Color.White, trackShape),
                )
            }
            if (thumb != null) {
                Image(
                    thumb, null,
                    Modifier.align(Alignment.CenterStart).offset(x = maxWidth * position - 11.dp).size(22.dp),
                )
            }
        }
    }
}

private fun actionColor(enabled: Boolean) = if (enabled) V3Glass.OnGlass else Color(0xB3FFFFFF)

private fun formatC(value: Float): String =
    NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }.format(value) + "°"

private fun Modifier.panelGlass(corner: Dp, highContrast: Boolean): Modifier {
    val shape = RoundedCornerShape(corner)
    return shadow(6.dp, shape, ambientColor = V3Glass.Shadow, spotColor = V3Glass.Shadow)
        .clip(shape)
        .background(if (highContrast) V3Glass.ContrastFill else V3Glass.Fill)
        .border(V3Glass.BorderWidth, if (highContrast) V3Glass.OnGlass else V3Glass.Border, shape)
}

@Composable
private fun PanelText(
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

private val ThermostatTickCenters = List(41) { index ->
    val angle = Math.toRadians(140.0 + index * 6.5)
    (135f + 133f * cos(angle).toFloat()) to (135f + 133f * sin(angle).toFloat())
}
