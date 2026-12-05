package com.aqaraassistant.app.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aqaraassistant.app.R
import com.aqaraassistant.app.automation.AutomationConstraintLogic
import com.aqaraassistant.app.automation.AutomationRuleCompat
import com.aqaraassistant.app.automation.LocalAutomationRule
import com.aqaraassistant.app.automation.ManualAutomationForm
import com.aqaraassistant.app.automation.SensorCompareOp
import com.aqaraassistant.app.automation.SensorField

data class AutomationSceneOption(val id: String, val name: String)

enum class ManualAutomationEditorMode { Phone, Sensor }

data class ManualAutomationEditorState(
    val mode: ManualAutomationEditorMode,
    val editingRule: LocalAutomationRule? = null,
)

@Composable
internal fun V3ManualAutomationEditorDialog(
    state: ManualAutomationEditorState,
    defaultGeofenceLat: Double?,
    defaultGeofenceLon: Double?,
    sceneOptions: List<AutomationSceneOption> = emptyList(),
    onRequestCurrentLocation: ((onResult: (Double, Double) -> Unit) -> Unit)? = null,
    onDismiss: () -> Unit,
    onSave: (LocalAutomationRule) -> Unit,
    onTrialRun: (LocalAutomationRule) -> Unit,
) {
    val seed = remember(state) {
        state.editingRule?.let { ManualAutomationForm.fromRule(it) }
            ?: ManualAutomationForm.Input(
                name = "",
                conditions = listOf(
                    if (state.mode == ManualAutomationEditorMode.Sensor) {
                        ManualAutomationForm.ConditionLine(type = ManualAutomationForm.ConditionType.AQARA_SENSOR)
                    } else {
                        ManualAutomationForm.ConditionLine(type = ManualAutomationForm.ConditionType.TIME)
                    },
                ),
                actions = listOf(ManualAutomationForm.ActionLine(type = ManualAutomationForm.ActionType.DEVICE)),
            )
    }
    val sensorOnly = state.mode == ManualAutomationEditorMode.Sensor
    var name by remember(seed) { mutableStateOf(seed.name) }
    var conditionLogic by remember(seed) { mutableStateOf(seed.conditionLogic) }
    val conditionLines = remember(seed) { mutableStateListOf(*seed.conditions.toTypedArray()) }
    val actionLines = remember(seed) { mutableStateListOf(*seed.actions.toTypedArray()) }
    var validationError by remember { mutableStateOf<String?>(null) }
    var mapOpenForIndex by remember { mutableStateOf<Int?>(null) }

    fun assembledInput() = ManualAutomationForm.Input(
        name = name,
        existingId = seed.existingId,
        enabled = seed.enabled,
        conditionLogic = conditionLogic,
        conditions = conditionLines.toList(),
        actions = actionLines.toList(),
    )

    mapOpenForIndex?.let { idx ->
        val line = conditionLines.getOrNull(idx) ?: return@let
        val lat = line.geoLat.toDoubleOrNull() ?: defaultGeofenceLat ?: 39.9
        val lon = line.geoLon.toDoubleOrNull() ?: defaultGeofenceLon ?: 116.4
        val r = line.geoRadius.toFloatOrNull() ?: 200f
        GeofenceMapPickerDialog(
            open = true,
            latitude = lat,
            longitude = lon,
            radiusMeters = r,
            onDismiss = { mapOpenForIndex = null },
            onConfirm = { la, lo, rad ->
                conditionLines[idx] = line.copy(
                    geoLat = la.toString(),
                    geoLon = lo.toString(),
                    geoRadius = rad.toInt().toString(),
                )
                mapOpenForIndex = null
            },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    when {
                        state.editingRule != null -> R.string.manual_editor_title_edit
                        sensorOnly -> R.string.manual_editor_title_sensor
                        else -> R.string.manual_editor_title_phone
                    },
                ),
            )
        },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                validationError?.let { Text(it, color = androidx.compose.ui.graphics.Color(0xFFEF4444)) }
                OutlinedTextField(
                    name,
                    { name = it },
                    Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.manual_editor_name)) },
                    singleLine = true,
                )
                Text(stringResource(R.string.manual_editor_conditions_header))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = conditionLogic == AutomationConstraintLogic.AND,
                        onClick = { conditionLogic = AutomationConstraintLogic.AND },
                        label = { Text("AND") },
                    )
                    FilterChip(
                        selected = conditionLogic == AutomationConstraintLogic.OR,
                        onClick = { conditionLogic = AutomationConstraintLogic.OR },
                        label = { Text("OR") },
                    )
                }
                conditionLines.forEachIndexed { index, line ->
                    ConditionLineEditor(
                        line = line,
                        sensorOnly = sensorOnly,
                        onChange = { conditionLines[index] = it },
                        onRemove = if (conditionLines.size > 1) ({ conditionLines.removeAt(index) }) else null,
                        onOpenMap = if (line.type == ManualAutomationForm.ConditionType.GEOFENCE) {
                            { mapOpenForIndex = index }
                        } else null,
                        onUseCurrentLocation = if (line.type == ManualAutomationForm.ConditionType.GEOFENCE) {
                            {
                                onRequestCurrentLocation?.invoke { la, lo ->
                                    conditionLines[index] = line.copy(geoLat = la.toString(), geoLon = lo.toString())
                                }
                            }
                        } else null,
                        defaultLat = defaultGeofenceLat,
                        defaultLon = defaultGeofenceLon,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ManualAutomationForm.ConditionType.entries.filter {
                        !sensorOnly || it == ManualAutomationForm.ConditionType.AQARA_SENSOR
                    }.forEach { t ->
                        TextButton(onClick = { conditionLines.add(ManualAutomationForm.ConditionLine(type = t)) }) {
                            Text("+${conditionTypeLabel(t)}")
                        }
                    }
                }
                }
                Text(stringResource(R.string.manual_editor_actions_header))
                actionLines.forEachIndexed { index, line ->
                    ActionLineEditor(
                        line = line,
                        sceneOptions = sceneOptions,
                        onChange = { actionLines[index] = it },
                        onMoveUp = if (index > 0) {
                            {
                                val prev = actionLines[index - 1]
                                actionLines[index - 1] = actionLines[index]
                                actionLines[index] = prev
                            }
                        } else null,
                        onMoveDown = if (index < actionLines.lastIndex) {
                            {
                                val next = actionLines[index + 1]
                                actionLines[index + 1] = actionLines[index]
                                actionLines[index] = next
                            }
                        } else null,
                        onRemove = if (actionLines.size > 1) ({ actionLines.removeAt(index) }) else null,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { actionLines.add(ManualAutomationForm.ActionLine(type = ManualAutomationForm.ActionType.DEVICE)) }) {
                        Text(stringResource(R.string.manual_editor_add_device_action))
                    }
                    TextButton(onClick = { actionLines.add(ManualAutomationForm.ActionLine(type = ManualAutomationForm.ActionType.SCENE)) }) {
                        Text(stringResource(R.string.manual_editor_add_scene_action))
                    }
                    TextButton(onClick = { actionLines.add(ManualAutomationForm.ActionLine(type = ManualAutomationForm.ActionType.SPEAK)) }) {
                        Text(stringResource(R.string.manual_editor_add_speak_action))
                    }
                    TextButton(onClick = { actionLines.add(ManualAutomationForm.ActionLine(type = ManualAutomationForm.ActionType.NOTIFY)) }) {
                        Text(stringResource(R.string.manual_editor_add_notify_action))
                    }
                    TextButton(onClick = { actionLines.add(ManualAutomationForm.ActionLine(type = ManualAutomationForm.ActionType.DELAY)) }) {
                        Text(stringResource(R.string.manual_editor_add_delay_action))
                    }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = {
                    ManualAutomationForm.build(assembledInput()).fold(
                        onSuccess = { onTrialRun(it) },
                        onFailure = { validationError = it.message },
                    )
                }) { Text(stringResource(R.string.automation_run_now)) }
                TextButton(onClick = {
                    ManualAutomationForm.build(assembledInput()).fold(
                        onSuccess = { onSave(it) },
                        onFailure = { validationError = it.message },
                    )
                }) { Text(stringResource(R.string.automation_preview_save)) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun ConditionLineEditor(
    line: ManualAutomationForm.ConditionLine,
    sensorOnly: Boolean,
    onChange: (ManualAutomationForm.ConditionLine) -> Unit,
    onRemove: (() -> Unit)?,
    onOpenMap: (() -> Unit)?,
    onUseCurrentLocation: (() -> Unit)?,
    defaultLat: Double?,
    defaultLon: Double?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!sensorOnly) {
                ManualAutomationForm.ConditionType.entries.filter {
                    it != ManualAutomationForm.ConditionType.AQARA_SENSOR
                }.forEach { t ->
                    FilterChip(
                        selected = line.type == t,
                        onClick = { onChange(line.copy(type = t)) },
                        label = { Text(conditionTypeLabel(t)) },
                    )
                }
            } else {
                FilterChip(selected = true, onClick = {}, label = { Text(conditionTypeLabel(ManualAutomationForm.ConditionType.AQARA_SENSOR)) })
            }
            onRemove?.let { TextButton(onClick = it) { Text(stringResource(R.string.action_remove)) } }
        }
        when (line.type) {
            ManualAutomationForm.ConditionType.TIME -> {
                OutlinedTextField(line.timeText, { onChange(line.copy(timeText = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_time)) }, singleLine = true)
                WeekdayChips(line.weekdayMask) { onChange(line.copy(weekdayMask = it)) }
            }
            ManualAutomationForm.ConditionType.TIME_WINDOW -> {
                OutlinedTextField(line.windowStart, { onChange(line.copy(windowStart = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_window_start)) }, singleLine = true)
                OutlinedTextField(line.windowEnd, { onChange(line.copy(windowEnd = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_window_end)) }, singleLine = true)
            }
            ManualAutomationForm.ConditionType.WEEKDAY -> WeekdayChips(line.weekdayMask) { onChange(line.copy(weekdayMask = it)) }
            ManualAutomationForm.ConditionType.WIFI -> {
                OutlinedTextField(line.wifiSsid, { onChange(line.copy(wifiSsid = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_wifi_ssid)) }, singleLine = true)
                ConnectChips(line.wifiOnConnect) { onChange(line.copy(wifiOnConnect = it)) }
            }
            ManualAutomationForm.ConditionType.BLUETOOTH -> {
                OutlinedTextField(line.btAddress, { onChange(line.copy(btAddress = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_bt_address)) }, singleLine = true)
                OutlinedTextField(line.btName, { onChange(line.copy(btName = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_bt_name)) }, singleLine = true)
                ConnectChips(line.btOnConnect) { onChange(line.copy(btOnConnect = it)) }
            }
            ManualAutomationForm.ConditionType.GEOFENCE -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onUseCurrentLocation?.invoke() }) {
                        Text(stringResource(R.string.manual_editor_use_current_location))
                    }
                    TextButton(onClick = { onOpenMap?.invoke() }) {
                        Text(stringResource(R.string.manual_editor_open_map))
                    }
                    TextButton(onClick = {
                        onChange(
                            line.copy(
                                geoLat = (line.geoLat.toDoubleOrNull() ?: defaultLat ?: 39.9).toString(),
                                geoLon = (line.geoLon.toDoubleOrNull() ?: defaultLon ?: 116.4).toString(),
                            ),
                        )
                    }) { Text(stringResource(R.string.manual_editor_use_cached_location)) }
                }
                OutlinedTextField(line.geoRadius, { onChange(line.copy(geoRadius = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_geo_radius)) }, singleLine = true)
                ConnectChipsEnterExit(line.geoOnEnter) { onChange(line.copy(geoOnEnter = it)) }
            }
            ManualAutomationForm.ConditionType.AQARA_SENSOR -> {
                OutlinedTextField(line.sensorEndpoint, { onChange(line.copy(sensorEndpoint = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_sensor_endpoint)) }, singleLine = true)
                OutlinedTextField(line.sensorName, { onChange(line.copy(sensorName = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_sensor_name)) }, singleLine = true)
                OutlinedTextField(line.sensorThreshold, { onChange(line.copy(sensorThreshold = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_sensor_threshold)) }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SensorField.entries.take(4).forEach { field ->
                        FilterChip(selected = line.sensorField == field, onClick = { onChange(line.copy(sensorField = field)) }, label = { Text(field.name.take(4)) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(SensorCompareOp.GT, SensorCompareOp.LT, SensorCompareOp.EQ).forEach { op ->
                        FilterChip(selected = line.sensorOperator == op, onClick = { onChange(line.copy(sensorOperator = op)) }, label = { Text(op.name) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionLineEditor(
    line: ManualAutomationForm.ActionLine,
    sceneOptions: List<AutomationSceneOption>,
    onChange: (ManualAutomationForm.ActionLine) -> Unit,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onRemove: (() -> Unit)?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ManualAutomationForm.ActionType.entries.forEach { t ->
                FilterChip(selected = line.type == t, onClick = { onChange(line.copy(type = t)) }, label = { Text(actionTypeLabel(t)) })
            }
            onMoveUp?.let { TextButton(onClick = it) { Text("↑") } }
            onMoveDown?.let { TextButton(onClick = it) { Text("↓") } }
            onRemove?.let { TextButton(onClick = it) { Text(stringResource(R.string.action_remove)) } }
        }
        when (line.type) {
            ManualAutomationForm.ActionType.DEVICE -> {
                OutlinedTextField(line.deviceQuery, { onChange(line.copy(deviceQuery = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_device_query)) }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = line.powerOn, onClick = { onChange(line.copy(powerOn = true)) }, label = { Text(stringResource(R.string.manual_editor_power_on)) })
                    FilterChip(selected = !line.powerOn, onClick = { onChange(line.copy(powerOn = false)) }, label = { Text(stringResource(R.string.manual_editor_power_off)) })
                }
            }
            ManualAutomationForm.ActionType.SCENE -> {
                if (sceneOptions.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        sceneOptions.take(6).forEach { sc ->
                            FilterChip(
                                selected = line.sceneId == sc.id,
                                onClick = { onChange(line.copy(sceneId = sc.id, sceneName = sc.name)) },
                                label = { Text(sc.name.take(8)) },
                            )
                        }
                    }
                }
                OutlinedTextField(line.sceneName, { onChange(line.copy(sceneName = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_scene_name)) }, singleLine = true)
            }
            ManualAutomationForm.ActionType.SPEAK ->
                OutlinedTextField(line.speakText, { onChange(line.copy(speakText = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_speak_text)) }, singleLine = false, maxLines = 3)
            ManualAutomationForm.ActionType.NOTIFY -> {
                OutlinedTextField(line.notifyTitle, { onChange(line.copy(notifyTitle = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_notify_title)) }, singleLine = true)
                OutlinedTextField(line.notifyBody, { onChange(line.copy(notifyBody = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_notify_body)) }, singleLine = true)
            }
            ManualAutomationForm.ActionType.DELAY -> {
                OutlinedTextField(line.delayMinutes, { onChange(line.copy(delayMinutes = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_delay_minutes)) }, singleLine = true)
                OutlinedTextField(line.delaySeconds, { onChange(line.copy(delaySeconds = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_delay_seconds)) }, singleLine = true)
            }
        }
    }
}

@Composable
private fun WeekdayChips(mask: Set<Int>, onChange: (Set<Int>) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        (1..7).forEach { day ->
            val selected = day in mask
            FilterChip(selected = selected, onClick = { onChange(if (selected) mask - day else mask + day) }, label = { Text(day.toString()) })
        }
    }
}

@Composable
private fun ConnectChips(onConnect: Boolean, onChange: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = onConnect, onClick = { onChange(true) }, label = { Text(stringResource(R.string.manual_editor_on_connect)) })
        FilterChip(selected = !onConnect, onClick = { onChange(false) }, label = { Text(stringResource(R.string.manual_editor_on_disconnect)) })
    }
}

@Composable
private fun ConnectChipsEnterExit(onEnter: Boolean, onChange: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = onEnter, onClick = { onChange(true) }, label = { Text(stringResource(R.string.manual_editor_geo_enter)) })
        FilterChip(selected = !onEnter, onClick = { onChange(false) }, label = { Text(stringResource(R.string.manual_editor_geo_exit)) })
    }
}

private fun conditionTypeLabel(t: ManualAutomationForm.ConditionType): String = when (t) {
    ManualAutomationForm.ConditionType.TIME -> "定时"
    ManualAutomationForm.ConditionType.TIME_WINDOW -> "时段"
    ManualAutomationForm.ConditionType.WEEKDAY -> "星期"
    ManualAutomationForm.ConditionType.WIFI -> "Wi‑Fi"
    ManualAutomationForm.ConditionType.BLUETOOTH -> "蓝牙"
    ManualAutomationForm.ConditionType.GEOFENCE -> "围栏"
    ManualAutomationForm.ConditionType.AQARA_SENSOR -> "传感器"
}

private fun actionTypeLabel(t: ManualAutomationForm.ActionType): String = when (t) {
    ManualAutomationForm.ActionType.DEVICE -> "设备"
    ManualAutomationForm.ActionType.SCENE -> "场景"
    ManualAutomationForm.ActionType.SPEAK -> "播报"
    ManualAutomationForm.ActionType.NOTIFY -> "通知"
    ManualAutomationForm.ActionType.DELAY -> "延时"
}

/** Summary for automation list rows. */
internal fun localAutomationSummary(rule: LocalAutomationRule): String {
    val parts = AutomationRuleCompat.resolvedConditions(rule).map { c ->
        when (c.kind) {
            com.aqaraassistant.app.automation.AutomationConditionKind.TIME ->
                c.time?.let { "${it.hour}:${it.minute.toString().padStart(2, '0')}" }.orEmpty()
            com.aqaraassistant.app.automation.AutomationConditionKind.WIFI -> c.wifi?.ssid.orEmpty()
            com.aqaraassistant.app.automation.AutomationConditionKind.BLUETOOTH ->
                c.bluetooth?.displayName.orEmpty().ifBlank { c.bluetooth?.deviceAddress.orEmpty() }
            com.aqaraassistant.app.automation.AutomationConditionKind.GEOFENCE -> "围栏"
            com.aqaraassistant.app.automation.AutomationConditionKind.AQARA_SENSOR -> c.sensor?.deviceName.orEmpty()
            com.aqaraassistant.app.automation.AutomationConditionKind.TIME_WINDOW -> "时段"
            com.aqaraassistant.app.automation.AutomationConditionKind.WEEKDAY -> "星期"
        }
    }.filter { it.isNotBlank() }
    return parts.joinToString(" · ").ifBlank { rule.name }
}