package com.aqaraassistant.app.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqaraassistant.app.R
import com.aqaraassistant.app.automation.AutomationConnectivityCatalog
import com.aqaraassistant.app.automation.AutomationConstraintLogic
import com.aqaraassistant.app.automation.AutomationEditorDraft
import com.aqaraassistant.app.automation.AutomationEditorSummaries
import com.aqaraassistant.app.automation.DeviceResolveHint
import com.aqaraassistant.app.automation.ManualAutomationForm
import com.aqaraassistant.app.automation.SensorCompareOp
import com.aqaraassistant.app.automation.SensorField
import com.aqaraassistant.designsystem.LocalV3Glass

private sealed interface EditorRoute {
    data object Main : EditorRoute
    data class PickTrigger(val category: TriggerCategory? = null) : EditorRoute
    data class PickState(val category: StateCategory? = null) : EditorRoute
    data class PickAction(val category: ActionCategory? = null) : EditorRoute
}

private enum class TriggerCategory { Device, Time, Bluetooth, Wifi, Location }
private enum class StateCategory { Device, TimeWindow, Wifi, Bluetooth, Location }
private enum class ActionCategory { Device, Scene, Notify, Delay, Speak }

data class AutomationSceneOption(val id: String, val label: String)

data class AutomationEditorCallbacks(
    val onClose: () -> Unit,
    val onSave: (AutomationEditorDraft) -> Unit,
    val onTrial: (AutomationEditorDraft) -> Unit,
    val onRequestCurrentLocation: ((Double, Double) -> Unit) -> Unit,
    val defaultLat: Double?,
    val defaultLon: Double?,
    val devices: List<DeviceResolveHint>,
    val scenes: List<AutomationSceneOption>,
    val isEdit: Boolean,
)

@Composable
internal fun V3AutomationEditorHost(
    draft: AutomationEditorDraft,
    callbacks: AutomationEditorCallbacks,
    highContrast: Boolean,
    onDraftChange: (AutomationEditorDraft) -> Unit,
) {
    var route by remember(draft.ruleId) { mutableStateOf<EditorRoute>(EditorRoute.Main) }
    val palette = LocalV3Glass.current
    var localDraft by remember(draft.ruleId) { mutableStateOf(draft) }

    fun update(block: AutomationEditorDraft.() -> Unit) {
        localDraft.apply(block)
        localDraft = localDraft.copy()
        onDraftChange(localDraft)
    }

    BackHandler {
        when (route) {
            EditorRoute.Main -> callbacks.onClose()
            is EditorRoute.PickTrigger -> route = if ((route as EditorRoute.PickTrigger).category == null) {
                EditorRoute.Main
            } else {
                EditorRoute.PickTrigger(null)
            }
            is EditorRoute.PickState -> route = if ((route as EditorRoute.PickState).category == null) {
                EditorRoute.Main
            } else {
                EditorRoute.PickState(null)
            }
            is EditorRoute.PickAction -> route = if ((route as EditorRoute.PickAction).category == null) {
                EditorRoute.Main
            } else {
                EditorRoute.PickAction(null)
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(palette.baseBg)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        when (val r = route) {
            EditorRoute.Main -> AutomationEditorMainScreen(
                draft = localDraft,
                highContrast = highContrast,
                isEdit = callbacks.isEdit,
                onNameChange = { update { name = it } },
                onEnabledChange = { update { enabled = it } },
                onExecuteOnceChange = { update { executeOnce = it } },
                onTriggerLogicChange = { update { triggerLogic = it } },
                onAddTrigger = { route = EditorRoute.PickTrigger(null) },
                onAddState = { route = EditorRoute.PickState(null) },
                onAddAction = { route = EditorRoute.PickAction(null) },
                onRemoveTrigger = { i -> update { triggers.removeAt(i) } },
                onRemoveState = { i -> update { states.removeAt(i) } },
                onRemoveAction = { i -> update { actions.removeAt(i) } },
                onMoveActionUp = { i ->
                    update {
                        val prev = actions[i - 1]
                        actions[i - 1] = actions[i]
                        actions[i] = prev
                    }
                },
                onMoveActionDown = { i ->
                    update {
                        val next = actions[i + 1]
                        actions[i + 1] = actions[i]
                        actions[i] = next
                    }
                },
                onTrial = { callbacks.onTrial(localDraft) },
                onSave = { callbacks.onSave(localDraft) },
                onClose = callbacks.onClose,
            )
            is EditorRoute.PickTrigger -> TriggerPickerFlow(
                r,
                localDraft,
                callbacks,
                highContrast,
                onRoute = { route = it },
                onAdd = { line ->
                    update {
                        if (name.isBlank()) name = suggestName()
                        triggers.add(line)
                    }
                    route = EditorRoute.Main
                },
            )
            is EditorRoute.PickState -> StatePickerFlow(
                r,
                callbacks,
                highContrast,
                onRoute = { route = it },
                onAdd = { line ->
                    update { states.add(line) }
                    route = EditorRoute.Main
                },
            )
            is EditorRoute.PickAction -> ActionPickerFlow(
                r,
                callbacks,
                highContrast,
                onRoute = { route = it },
                onAdd = { line ->
                    update {
                        if (name.isBlank()) name = suggestName()
                        actions.add(line)
                    }
                    route = EditorRoute.Main
                },
            )
        }
    }
}

@Composable
private fun EditorTopBar(
    title: String,
    canSave: Boolean,
    onBack: () -> Unit,
    onSave: (() -> Unit)? = null,
) {
    val palette = LocalV3Glass.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = palette.onGlass)
        }
        Text(title, modifier = Modifier.weight(1f), color = palette.onGlass, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        if (onSave != null) {
            TextButton(onClick = onSave, enabled = canSave) {
                Text(stringResource(R.string.automation_editor_save), color = if (canSave) palette.onGlass else palette.secondaryText)
            }
        }
    }
}

@Composable
private fun AutomationEditorMainScreen(
    draft: AutomationEditorDraft,
    highContrast: Boolean,
    isEdit: Boolean,
    onNameChange: (String) -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onExecuteOnceChange: (Boolean) -> Unit,
    onTriggerLogicChange: (AutomationConstraintLogic) -> Unit,
    onAddTrigger: () -> Unit,
    onAddState: () -> Unit,
    onAddAction: () -> Unit,
    onRemoveTrigger: (Int) -> Unit,
    onRemoveState: (Int) -> Unit,
    onRemoveAction: (Int) -> Unit,
    onMoveActionUp: (Int) -> Unit,
    onMoveActionDown: (Int) -> Unit,
    onTrial: () -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
) {
    val title = if (isEdit) {
        stringResource(R.string.automation_editor_title_edit)
    } else {
        stringResource(R.string.automation_editor_title_new)
    }
    Column(Modifier.fillMaxSize()) {
        EditorTopBar(title, draft.canSave(), onBack = onClose, onSave = onSave)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(
                value = draft.name.ifBlank { draft.suggestName() },
                onValueChange = onNameChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.manual_editor_name)) },
                singleLine = true,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.automation_editor_enabled), color = LocalV3Glass.current.onGlass)
                Switch(checked = draft.enabled, onCheckedChange = onEnabledChange)
            }
            SectionHeader("当")
            if (draft.triggers.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = draft.triggerLogic == AutomationConstraintLogic.AND,
                        onClick = { onTriggerLogicChange(AutomationConstraintLogic.AND) },
                        label = { Text(stringResource(R.string.automation_logic_all)) },
                    )
                    FilterChip(
                        selected = draft.triggerLogic == AutomationConstraintLogic.OR,
                        onClick = { onTriggerLogicChange(AutomationConstraintLogic.OR) },
                        label = { Text(stringResource(R.string.automation_logic_any)) },
                    )
                }
            }
            GlassCard(highContrast) {
                draft.triggers.forEachIndexed { i, line ->
                    ConditionRow(AutomationEditorSummaries.conditionSummary(line), onDelete = { onRemoveTrigger(i) })
                }
                AddRow(stringResource(R.string.automation_add_trigger), onAddTrigger)
            }
            SectionHeader("且")
            Text(stringResource(R.string.automation_optional_state_hint), color = LocalV3Glass.current.secondaryText, fontSize = 12.sp)
            GlassCard(highContrast) {
                draft.states.forEachIndexed { i, line ->
                    ConditionRow(AutomationEditorSummaries.conditionSummary(line), onDelete = { onRemoveState(i) })
                }
                AddRow(stringResource(R.string.automation_add_state), onAddState)
            }
            SectionHeader("就")
            GlassCard(highContrast) {
                draft.actions.forEachIndexed { i, line ->
                    ActionRow(
                        AutomationEditorSummaries.actionSummary(line),
                        onDelete = { onRemoveAction(i) },
                        onUp = if (i > 0) ({ onMoveActionUp(i) }) else null,
                        onDown = if (i < draft.actions.lastIndex) ({ onMoveActionDown(i) }) else null,
                    )
                }
                AddRow(stringResource(R.string.automation_add_action), onAddAction)
            }
            GlassCard(highContrast) {
                TextButton(onClick = onTrial, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.automation_editor_trial))
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.automation_execute_once), color = LocalV3Glass.current.onGlass)
                        Text(stringResource(R.string.automation_execute_once_hint), color = LocalV3Glass.current.secondaryText, fontSize = 11.sp)
                    }
                    Switch(checked = draft.executeOnce, onCheckedChange = onExecuteOnceChange)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(text, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = LocalV3Glass.current.onGlass)
}

@Composable
private fun GlassCard(highContrast: Boolean, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().homeGlass(16.dp, highContrast).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        content()
    }
}

@Composable
private fun AddRow(label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Add, contentDescription = null, tint = Color(0xFF38BDF8))
        Text(label, modifier = Modifier.padding(start = 8.dp), color = Color(0xFF38BDF8))
    }
}

@Composable
private fun ConditionRow(summary: String, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(summary, modifier = Modifier.weight(1f), color = LocalV3Glass.current.onGlass, fontSize = 14.sp)
        IconButton(onClick = onDelete) {
            Icon(Icons.Default.Delete, contentDescription = null, tint = LocalV3Glass.current.secondaryText)
        }
    }
}

@Composable
private fun ActionRow(summary: String, onDelete: () -> Unit, onUp: (() -> Unit)?, onDown: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(summary, modifier = Modifier.weight(1f), color = LocalV3Glass.current.onGlass, fontSize = 14.sp)
        onUp?.let { TextButton(onClick = it) { Text("↑") } }
        onDown?.let { TextButton(onClick = it) { Text("↓") } }
        IconButton(onClick = onDelete) {
            Icon(Icons.Default.Delete, contentDescription = null, tint = LocalV3Glass.current.secondaryText)
        }
    }
}

@Composable
private fun CategoryListScreen(
    title: String,
    items: List<Pair<String, String>>,
    highContrast: Boolean,
    onBack: () -> Unit,
    onPick: (Int) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        EditorTopBar(title, canSave = false, onBack = onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items.forEachIndexed { index, (t, sub) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .homeGlass(14.dp, highContrast)
                        .clickable { onPick(index) }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(t, fontWeight = FontWeight.Medium, color = LocalV3Glass.current.onGlass)
                        Text(sub, fontSize = 12.sp, color = LocalV3Glass.current.secondaryText)
                    }
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = LocalV3Glass.current.secondaryText)
                }
            }
        }
    }
}

@Composable
private fun TriggerPickerFlow(
    route: EditorRoute.PickTrigger,
    draft: AutomationEditorDraft,
    callbacks: AutomationEditorCallbacks,
    highContrast: Boolean,
    onRoute: (EditorRoute) -> Unit,
    onAdd: (ManualAutomationForm.ConditionLine) -> Unit,
) {
    val context = LocalContext.current
    val cat = route.category
    if (cat == null) {
        CategoryListScreen(
            title = stringResource(R.string.automation_pick_trigger),
            items = listOf(
                "设备" to stringResource(R.string.automation_example_device),
                "时间" to stringResource(R.string.automation_example_time),
                "蓝牙" to stringResource(R.string.automation_example_bt),
                "Wi‑Fi" to stringResource(R.string.automation_example_wifi),
                "位置" to stringResource(R.string.automation_example_location),
            ),
            highContrast = highContrast,
            onBack = { onRoute(EditorRoute.Main) },
            onPick = { onRoute(EditorRoute.PickTrigger(TriggerCategory.entries[it])) },
        )
        return
    }
    when (cat) {
        TriggerCategory.Device -> DeviceSensorConfig(callbacks.devices, highContrast, { onRoute(EditorRoute.PickTrigger(null)) }) { ep, name, field, op, thr ->
            onAdd(
                ManualAutomationForm.ConditionLine(
                    type = ManualAutomationForm.ConditionType.AQARA_SENSOR,
                    sensorEndpoint = ep,
                    sensorName = name,
                    sensorField = field,
                    sensorOperator = op,
                    sensorThreshold = thr,
                ),
            )
        }
        TriggerCategory.Time -> TimeConfig(highContrast, { onRoute(EditorRoute.PickTrigger(null)) }) { line -> onAdd(line) }
        TriggerCategory.Bluetooth -> BluetoothConfig(context, highContrast, { onRoute(EditorRoute.PickTrigger(null)) }) { onAdd(it) }
        TriggerCategory.Wifi -> WifiConfig(context, highContrast, { onRoute(EditorRoute.PickTrigger(null)) }) { onAdd(it) }
        TriggerCategory.Location -> LocationConfig(
            draft,
            callbacks,
            highContrast,
            { onRoute(EditorRoute.PickTrigger(null)) },
        ) { onAdd(it) }
    }
}

@Composable
private fun StatePickerFlow(
    route: EditorRoute.PickState,
    callbacks: AutomationEditorCallbacks,
    highContrast: Boolean,
    onRoute: (EditorRoute) -> Unit,
    onAdd: (ManualAutomationForm.ConditionLine) -> Unit,
) {
    val context = LocalContext.current
    val cat = route.category
    if (cat == null) {
        CategoryListScreen(
            title = stringResource(R.string.automation_pick_state),
            items = listOf(
                "设备状态" to stringResource(R.string.automation_example_state_device),
                "时间段" to stringResource(R.string.automation_example_state_time),
                "Wi‑Fi" to stringResource(R.string.automation_example_state_wifi),
                "蓝牙" to stringResource(R.string.automation_example_state_bt),
                "位置" to stringResource(R.string.automation_example_state_location),
            ),
            highContrast = highContrast,
            onBack = { onRoute(EditorRoute.Main) },
            onPick = { onRoute(EditorRoute.PickState(StateCategory.entries[it])) },
        )
        return
    }
    when (cat) {
        StateCategory.Device -> DeviceSensorConfig(callbacks.devices, highContrast, { onRoute(EditorRoute.PickState(null)) }) { ep, name, field, op, thr ->
            onAdd(
                ManualAutomationForm.ConditionLine(
                    type = ManualAutomationForm.ConditionType.AQARA_SENSOR,
                    sensorEndpoint = ep,
                    sensorName = name,
                    sensorField = field,
                    sensorOperator = op,
                    sensorThreshold = thr,
                ),
            )
        }
        StateCategory.TimeWindow -> TimeWindowConfig(highContrast, { onRoute(EditorRoute.PickState(null)) }) { onAdd(it) }
        StateCategory.Wifi -> WifiConfig(context, highContrast, { onRoute(EditorRoute.PickState(null)) }, defaultOnConnect = true) { onAdd(it) }
        StateCategory.Bluetooth -> BluetoothConfig(context, highContrast, { onRoute(EditorRoute.PickState(null)) }, defaultOnConnect = true) { onAdd(it) }
        StateCategory.Location -> LocationConfig(
            AutomationEditorDraft(),
            callbacks,
            highContrast,
            { onRoute(EditorRoute.PickState(null)) },
            enterDefault = true,
            asState = true,
        ) { onAdd(it) }
    }
}

@Composable
private fun ActionPickerFlow(
    route: EditorRoute.PickAction,
    callbacks: AutomationEditorCallbacks,
    highContrast: Boolean,
    onRoute: (EditorRoute) -> Unit,
    onAdd: (ManualAutomationForm.ActionLine) -> Unit,
) {
    val cat = route.category
    if (cat == null) {
        CategoryListScreen(
            title = stringResource(R.string.automation_pick_action),
            items = listOf(
                "设备" to stringResource(R.string.automation_example_action_device),
                "延时" to stringResource(R.string.automation_example_action_delay),
                "场景" to stringResource(R.string.automation_example_action_scene),
                "通知及推送" to stringResource(R.string.automation_example_action_notify),
                "语音播报" to stringResource(R.string.automation_example_action_speak),
            ),
            highContrast = highContrast,
            onBack = { onRoute(EditorRoute.Main) },
            onPick = { onRoute(EditorRoute.PickAction(ActionCategory.entries[it])) },
        )
        return
    }
    when (cat) {
        ActionCategory.Device -> DeviceActionConfig(highContrast, { onRoute(EditorRoute.PickAction(null)) }) { onAdd(it) }
        ActionCategory.Scene -> SceneActionConfig(callbacks.scenes, highContrast, { onRoute(EditorRoute.PickAction(null)) }) { onAdd(it) }
        ActionCategory.Notify -> NotifyActionConfig(highContrast, { onRoute(EditorRoute.PickAction(null)) }) { onAdd(it) }
        ActionCategory.Delay -> DelayActionConfig(highContrast, { onRoute(EditorRoute.PickAction(null)) }) { onAdd(it) }
        ActionCategory.Speak -> SpeakActionConfig(highContrast, { onRoute(EditorRoute.PickAction(null)) }) { onAdd(it) }
    }
}

@Composable
private fun TimeConfig(highContrast: Boolean, onBack: () -> Unit, onDone: (ManualAutomationForm.ConditionLine) -> Unit) {
    var time by remember { mutableStateOf("08:00") }
    Column(Modifier.fillMaxSize()) {
        EditorTopBar(stringResource(R.string.automation_cfg_time), false, onBack)
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(time, { time = it }, Modifier.fillMaxWidth(), label = { Text("HH:mm") })
            TextButton(onClick = {
                onDone(ManualAutomationForm.ConditionLine(type = ManualAutomationForm.ConditionType.TIME, timeText = time))
            }) { Text(stringResource(R.string.action_confirm)) }
        }
    }
}

@Composable
private fun TimeWindowConfig(highContrast: Boolean, onBack: () -> Unit, onDone: (ManualAutomationForm.ConditionLine) -> Unit) {
    var start by remember { mutableStateOf("22:00") }
    var end by remember { mutableStateOf("06:00") }
    Column(Modifier.fillMaxSize()) {
        EditorTopBar(stringResource(R.string.automation_cfg_time_window), false, onBack)
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(start, { start = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_window_start)) })
            OutlinedTextField(end, { end = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_window_end)) })
            TextButton(onClick = {
                onDone(
                    ManualAutomationForm.ConditionLine(
                        type = ManualAutomationForm.ConditionType.TIME_WINDOW,
                        windowStart = start,
                        windowEnd = end,
                    ),
                )
            }) { Text(stringResource(R.string.action_confirm)) }
        }
    }
}

@Composable
private fun BluetoothConfig(
    context: android.content.Context,
    highContrast: Boolean,
    onBack: () -> Unit,
    defaultOnConnect: Boolean = true,
    onDone: (ManualAutomationForm.ConditionLine) -> Unit,
) {
    val devices = remember { AutomationConnectivityCatalog.bondedBluetoothDevices(context) }
    var manualAddr by remember { mutableStateOf("") }
    var onConnect by remember { mutableStateOf(defaultOnConnect) }
    Column(Modifier.fillMaxSize()) {
        EditorTopBar(stringResource(R.string.automation_cfg_bluetooth), false, onBack)
        Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (devices.isEmpty()) {
                Text(stringResource(R.string.automation_bt_permission_hint), color = LocalV3Glass.current.secondaryText, fontSize = 12.sp)
                OutlinedTextField(manualAddr, { manualAddr = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_bt_address)) })
            } else {
                devices.forEach { d ->
                    TextButton(onClick = {
                        onDone(
                            ManualAutomationForm.ConditionLine(
                                type = ManualAutomationForm.ConditionType.BLUETOOTH,
                                btAddress = d.address,
                                btName = d.name,
                                btOnConnect = onConnect,
                            ),
                        )
                    }) { Text(d.name) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = onConnect, onClick = { onConnect = true }, label = { Text(stringResource(R.string.manual_editor_on_connect)) })
                FilterChip(selected = !onConnect, onClick = { onConnect = false }, label = { Text(stringResource(R.string.manual_editor_on_disconnect)) })
            }
            if (manualAddr.isNotBlank()) {
                TextButton(onClick = {
                    onDone(
                        ManualAutomationForm.ConditionLine(
                            type = ManualAutomationForm.ConditionType.BLUETOOTH,
                            btAddress = manualAddr,
                            btOnConnect = onConnect,
                        ),
                    )
                }) { Text(stringResource(R.string.action_confirm)) }
            }
        }
    }
}

@Composable
private fun WifiConfig(
    context: android.content.Context,
    highContrast: Boolean,
    onBack: () -> Unit,
    defaultOnConnect: Boolean = true,
    onDone: (ManualAutomationForm.ConditionLine) -> Unit,
) {
    var ssid by remember { mutableStateOf("") }
    var onConnect by remember { mutableStateOf(defaultOnConnect) }
    val options = remember(ssid) { AutomationConnectivityCatalog.wifiOptions(context, ssid) }
    Column(Modifier.fillMaxSize()) {
        EditorTopBar(stringResource(R.string.automation_cfg_wifi), false, onBack)
        Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(ssid, { ssid = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_wifi_ssid)) })
            options.forEach { opt ->
                TextButton(onClick = {
                    onDone(
                        ManualAutomationForm.ConditionLine(
                            type = ManualAutomationForm.ConditionType.WIFI,
                            wifiSsid = opt.ssid,
                            wifiOnConnect = onConnect,
                        ),
                    )
                }) { Text(opt.label) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = onConnect, onClick = { onConnect = true }, label = { Text(stringResource(R.string.manual_editor_on_connect)) })
                FilterChip(selected = !onConnect, onClick = { onConnect = false }, label = { Text(stringResource(R.string.manual_editor_on_disconnect)) })
            }
            if (ssid.isNotBlank()) {
                TextButton(onClick = {
                    onDone(
                        ManualAutomationForm.ConditionLine(
                            type = ManualAutomationForm.ConditionType.WIFI,
                            wifiSsid = ssid.trim(),
                            wifiOnConnect = onConnect,
                        ),
                    )
                }) { Text(stringResource(R.string.action_confirm)) }
            }
        }
    }
}

@Composable
private fun LocationConfig(
    draft: AutomationEditorDraft,
    callbacks: AutomationEditorCallbacks,
    highContrast: Boolean,
    onBack: () -> Unit,
    enterDefault: Boolean = true,
    asState: Boolean = false,
    onDone: (ManualAutomationForm.ConditionLine) -> Unit,
) {
    var lat by remember { mutableStateOf(callbacks.defaultLat?.toString().orEmpty()) }
    var lon by remember { mutableStateOf(callbacks.defaultLon?.toString().orEmpty()) }
    var radius by remember { mutableStateOf("200") }
    var onEnter by remember { mutableStateOf(enterDefault) }
    var mapOpen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        EditorTopBar(stringResource(R.string.automation_cfg_location), false, onBack)
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { callbacks.onRequestCurrentLocation { la, lo -> lat = la.toString(); lon = lo.toString() } }) {
                Text(stringResource(R.string.manual_editor_use_current_location))
            }
            TextButton(onClick = { mapOpen = true }) { Text(stringResource(R.string.manual_editor_open_map)) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("100", "200", "500").forEach { r ->
                    FilterChip(selected = radius == r, onClick = { radius = r }, label = { Text("${r}m") })
                }
            }
            if (!asState) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = onEnter, onClick = { onEnter = true }, label = { Text(stringResource(R.string.manual_editor_geo_enter)) })
                    FilterChip(selected = !onEnter, onClick = { onEnter = false }, label = { Text(stringResource(R.string.manual_editor_geo_exit)) })
                }
            }
            TextButton(onClick = {
                onDone(
                    ManualAutomationForm.ConditionLine(
                        type = ManualAutomationForm.ConditionType.GEOFENCE,
                        geoLat = lat,
                        geoLon = lon,
                        geoRadius = radius,
                        geoOnEnter = if (asState) true else onEnter,
                    ),
                )
            }) { Text(stringResource(R.string.action_confirm)) }
        }
    }
    val latD = lat.toDoubleOrNull() ?: callbacks.defaultLat ?: 39.9
    val lonD = lon.toDoubleOrNull() ?: callbacks.defaultLon ?: 116.4
  GeofenceMapPickerDialog(
        open = mapOpen,
        latitude = latD,
        longitude = lonD,
        radiusMeters = radius.toFloatOrNull() ?: 200f,
        onDismiss = { mapOpen = false },
        onConfirm = { la, lo, rad ->
            lat = la.toString()
            lon = lo.toString()
            radius = rad.toInt().toString()
            mapOpen = false
        },
    )
}

@Composable
private fun DeviceSensorConfig(
    devices: List<DeviceResolveHint>,
    highContrast: Boolean,
    onBack: () -> Unit,
    onDone: (String, String, SensorField, SensorCompareOp, String) -> Unit,
) {
    var field by remember { mutableStateOf(SensorField.CONTACT) }
    var op by remember { mutableStateOf(SensorCompareOp.EQ) }
    var thr by remember { mutableStateOf("on") }
    Column(Modifier.fillMaxSize()) {
        EditorTopBar(stringResource(R.string.automation_cfg_sensor), false, onBack)
        Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            devices.forEach { d ->
                TextButton(onClick = { onDone(d.endpointId, d.displayName, field, op, thr) }) {
                    Text("${d.displayName} · ${d.roomName}")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(SensorField.CONTACT, SensorField.MOTION, SensorField.TEMPERATURE, SensorField.HUMIDITY).forEach { f ->
                    FilterChip(selected = field == f, onClick = { field = f }, label = { Text(f.name.take(5)) })
                }
            }
            OutlinedTextField(thr, { thr = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_sensor_threshold)) })
        }
    }
}

@Composable
private fun DeviceActionConfig(highContrast: Boolean, onBack: () -> Unit, onDone: (ManualAutomationForm.ActionLine) -> Unit) {
    var q by remember { mutableStateOf("") }
    var on by remember { mutableStateOf(true) }
    Column(Modifier.fillMaxSize()) {
        EditorTopBar(stringResource(R.string.automation_cfg_action_device), false, onBack)
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_device_query)) })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = on, onClick = { on = true }, label = { Text(stringResource(R.string.manual_editor_power_on)) })
                FilterChip(selected = !on, onClick = { on = false }, label = { Text(stringResource(R.string.manual_editor_power_off)) })
            }
            TextButton(onClick = {
                onDone(ManualAutomationForm.ActionLine(type = ManualAutomationForm.ActionType.DEVICE, deviceQuery = q, powerOn = on))
            }) { Text(stringResource(R.string.action_confirm)) }
        }
    }
}

@Composable
private fun SceneActionConfig(scenes: List<AutomationSceneOption>, highContrast: Boolean, onBack: () -> Unit, onDone: (ManualAutomationForm.ActionLine) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        EditorTopBar(stringResource(R.string.automation_cfg_action_scene), false, onBack)
        Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState())) {
            scenes.forEach { sc ->
                TextButton(onClick = {
                    onDone(ManualAutomationForm.ActionLine(type = ManualAutomationForm.ActionType.SCENE, sceneId = sc.id, sceneName = sc.label))
                }) { Text(sc.label) }
            }
        }
    }
}

@Composable
private fun NotifyActionConfig(highContrast: Boolean, onBack: () -> Unit, onDone: (ManualAutomationForm.ActionLine) -> Unit) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        EditorTopBar(stringResource(R.string.automation_cfg_action_notify), false, onBack)
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_notify_title)) })
            OutlinedTextField(body, { body = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_notify_body)) })
            TextButton(onClick = {
                onDone(ManualAutomationForm.ActionLine(type = ManualAutomationForm.ActionType.NOTIFY, notifyTitle = title, notifyBody = body))
            }) { Text(stringResource(R.string.action_confirm)) }
        }
    }
}

@Composable
private fun DelayActionConfig(highContrast: Boolean, onBack: () -> Unit, onDone: (ManualAutomationForm.ActionLine) -> Unit) {
    var min by remember { mutableStateOf("0") }
    var sec by remember { mutableStateOf("30") }
    Column(Modifier.fillMaxSize()) {
        EditorTopBar(stringResource(R.string.automation_cfg_action_delay), false, onBack)
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(min, { min = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_delay_minutes)) })
            OutlinedTextField(sec, { sec = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_delay_seconds)) })
            TextButton(onClick = {
                onDone(ManualAutomationForm.ActionLine(type = ManualAutomationForm.ActionType.DELAY, delayMinutes = min, delaySeconds = sec))
            }) { Text(stringResource(R.string.action_confirm)) }
        }
    }
}

@Composable
private fun SpeakActionConfig(highContrast: Boolean, onBack: () -> Unit, onDone: (ManualAutomationForm.ActionLine) -> Unit) {
    var text by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        EditorTopBar(stringResource(R.string.automation_cfg_action_speak), false, onBack)
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_speak_text)) })
            TextButton(onClick = {
                onDone(ManualAutomationForm.ActionLine(type = ManualAutomationForm.ActionType.SPEAK, speakText = text))
            }) { Text(stringResource(R.string.action_confirm)) }
        }
    }
}