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
import com.aqaraassistant.app.automation.AutomationTriggerKind
import com.aqaraassistant.app.automation.LocalAutomationRule
import com.aqaraassistant.app.automation.ManualAutomationForm
import com.aqaraassistant.app.automation.SensorCompareOp
import com.aqaraassistant.app.automation.SensorField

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
    onDismiss: () -> Unit,
    onSave: (LocalAutomationRule) -> Unit,
    onTrialRun: (LocalAutomationRule) -> Unit,
) {
    val seed = remember(state) {
        state.editingRule?.let { ManualAutomationForm.fromRule(it) }
            ?: ManualAutomationForm.Input(
                name = "",
                triggerKind = if (state.mode == ManualAutomationEditorMode.Sensor) {
                    AutomationTriggerKind.AQARA_SENSOR
                } else {
                    AutomationTriggerKind.TIME
                },
                deviceActions = listOf(ManualAutomationForm.DeviceActionLine("")),
            )
    }
    val sensorOnly = state.mode == ManualAutomationEditorMode.Sensor
    var name by remember(seed) { mutableStateOf(seed.name) }
    var triggerKind by remember(seed) { mutableStateOf(seed.triggerKind) }
    var timeText by remember(seed) { mutableStateOf(seed.timeText) }
    var wifiSsid by remember(seed) { mutableStateOf(seed.wifiSsid) }
    var wifiOnConnect by remember(seed) { mutableStateOf(seed.wifiOnConnect) }
    var btAddress by remember(seed) { mutableStateOf(seed.btAddress) }
    var btName by remember(seed) { mutableStateOf(seed.btName) }
    var btOnConnect by remember(seed) { mutableStateOf(seed.btOnConnect) }
    var geoLat by remember(seed) { mutableStateOf(seed.geoLat.ifBlank { defaultGeofenceLat?.toString().orEmpty() }) }
    var geoLon by remember(seed) { mutableStateOf(seed.geoLon.ifBlank { defaultGeofenceLon?.toString().orEmpty() }) }
    var geoRadius by remember(seed) { mutableStateOf(seed.geoRadius) }
    var geoOnEnter by remember(seed) { mutableStateOf(seed.geoOnEnter) }
    var sensorEndpoint by remember(seed) { mutableStateOf(seed.sensorEndpoint) }
    var sensorName by remember(seed) { mutableStateOf(seed.sensorName) }
    var sensorThreshold by remember(seed) { mutableStateOf(seed.sensorThreshold) }
    var sensorField by remember(seed) { mutableStateOf(seed.sensorField) }
    var sensorOperator by remember(seed) { mutableStateOf(seed.sensorOperator) }
    var windowStart by remember(seed) { mutableStateOf(seed.windowStart) }
    var windowEnd by remember(seed) { mutableStateOf(seed.windowEnd) }
    var weekdayMask by remember(seed) { mutableStateOf(seed.weekdayMask) }
    var constraintLogic by remember(seed) { mutableStateOf(seed.constraintLogic) }
    val actionLines = remember(seed) { mutableStateListOf(*seed.deviceActions.toTypedArray()) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val phoneKinds = listOf(
        AutomationTriggerKind.TIME,
        AutomationTriggerKind.WIFI,
        AutomationTriggerKind.BLUETOOTH,
        AutomationTriggerKind.GEOFENCE,
    )

    fun assembledInput() = ManualAutomationForm.Input(
        name = name,
        existingId = seed.existingId,
        enabled = seed.enabled,
        triggerKind = triggerKind,
        timeText = timeText,
        wifiSsid = wifiSsid,
        wifiOnConnect = wifiOnConnect,
        btAddress = btAddress,
        btName = btName,
        btOnConnect = btOnConnect,
        geoLat = geoLat,
        geoLon = geoLon,
        geoRadius = geoRadius,
        geoOnEnter = geoOnEnter,
        sensorEndpoint = sensorEndpoint,
        sensorName = sensorName,
        sensorField = sensorField,
        sensorOperator = sensorOperator,
        sensorThreshold = sensorThreshold,
        constraintLogic = constraintLogic,
        windowStart = windowStart,
        windowEnd = windowEnd,
        weekdayMask = weekdayMask,
        deviceActions = actionLines.toList(),
    )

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
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_name)) }, singleLine = true)
                if (!sensorOnly) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        phoneKinds.forEach { kind ->
                            FilterChip(selected = triggerKind == kind, onClick = { triggerKind = kind }, label = { Text(triggerKindLabel(kind)) })
                        }
                    }
                }
                when (triggerKind) {
                    AutomationTriggerKind.TIME -> OutlinedTextField(timeText, { timeText = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_time)) }, singleLine = true)
                    AutomationTriggerKind.WIFI -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(wifiSsid, { wifiSsid = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_wifi_ssid)) }, singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = wifiOnConnect, onClick = { wifiOnConnect = true }, label = { Text(stringResource(R.string.manual_editor_on_connect)) })
                            FilterChip(selected = !wifiOnConnect, onClick = { wifiOnConnect = false }, label = { Text(stringResource(R.string.manual_editor_on_disconnect)) })
                        }
                    }
                    AutomationTriggerKind.BLUETOOTH -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(btAddress, { btAddress = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_bt_address)) }, singleLine = true)
                        OutlinedTextField(btName, { btName = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_bt_name)) }, singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = btOnConnect, onClick = { btOnConnect = true }, label = { Text(stringResource(R.string.manual_editor_on_connect)) })
                            FilterChip(selected = !btOnConnect, onClick = { btOnConnect = false }, label = { Text(stringResource(R.string.manual_editor_on_disconnect)) })
                        }
                    }
                    AutomationTriggerKind.GEOFENCE -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                defaultGeofenceLat?.let { geoLat = it.toString() }
                                defaultGeofenceLon?.let { geoLon = it.toString() }
                            }) { Text(stringResource(R.string.manual_editor_use_cached_location)) }
                        }
                        OutlinedTextField(geoLat, { geoLat = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_lat)) }, singleLine = true)
                        OutlinedTextField(geoLon, { geoLon = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_lon)) }, singleLine = true)
                        OutlinedTextField(geoRadius, { geoRadius = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_geo_radius)) }, singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = geoOnEnter, onClick = { geoOnEnter = true }, label = { Text(stringResource(R.string.manual_editor_geo_enter)) })
                            FilterChip(selected = !geoOnEnter, onClick = { geoOnEnter = false }, label = { Text(stringResource(R.string.manual_editor_geo_exit)) })
                        }
                    }
                    AutomationTriggerKind.AQARA_SENSOR -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(sensorEndpoint, { sensorEndpoint = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_sensor_endpoint)) }, singleLine = true)
                        OutlinedTextField(sensorName, { sensorName = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_sensor_name)) }, singleLine = true)
                        OutlinedTextField(sensorThreshold, { sensorThreshold = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_sensor_threshold)) }, singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SensorField.entries.take(4).forEach { field ->
                                FilterChip(selected = sensorField == field, onClick = { sensorField = field }, label = { Text(field.name.take(4)) })
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(SensorCompareOp.GT, SensorCompareOp.LT, SensorCompareOp.EQ).forEach { op ->
                                FilterChip(selected = sensorOperator == op, onClick = { sensorOperator = op }, label = { Text(op.name) })
                            }
                        }
                    }
                }
                Text(stringResource(R.string.manual_editor_constraints_header), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = constraintLogic == AutomationConstraintLogic.AND, onClick = { constraintLogic = AutomationConstraintLogic.AND }, label = { Text("AND") })
                    FilterChip(selected = constraintLogic == AutomationConstraintLogic.OR, onClick = { constraintLogic = AutomationConstraintLogic.OR }, label = { Text("OR") })
                }
                OutlinedTextField(windowStart, { windowStart = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_window_start)) }, singleLine = true, placeholder = { Text("22:00") })
                OutlinedTextField(windowEnd, { windowEnd = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.manual_editor_window_end)) }, singleLine = true, placeholder = { Text("06:00") })
                if (triggerKind != AutomationTriggerKind.TIME) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        (1..7).forEach { day ->
                            val selected = day in weekdayMask
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    weekdayMask = if (selected) weekdayMask - day else weekdayMask + day
                                },
                                label = { Text(day.toString()) },
                            )
                        }
                    }
                }
                Text(stringResource(R.string.manual_editor_actions_header))
                actionLines.forEachIndexed { index, line ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedTextField(
                            value = line.deviceQuery,
                            onValueChange = { v -> actionLines[index] = line.copy(deviceQuery = v) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("${stringResource(R.string.manual_editor_device_query)} #${index + 1}") },
                            singleLine = true,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = line.powerOn, onClick = { actionLines[index] = line.copy(powerOn = true) }, label = { Text(stringResource(R.string.manual_editor_power_on)) })
                            FilterChip(selected = !line.powerOn, onClick = { actionLines[index] = line.copy(powerOn = false) }, label = { Text(stringResource(R.string.manual_editor_power_off)) })
                            if (actionLines.size > 1) {
                                TextButton(onClick = { actionLines.removeAt(index) }) { Text(stringResource(R.string.action_remove)) }
                            }
                        }
                    }
                }
                TextButton(onClick = { actionLines.add(ManualAutomationForm.DeviceActionLine("")) }) {
                    Text(stringResource(R.string.manual_editor_add_action))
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

private fun triggerKindLabel(kind: AutomationTriggerKind): String = when (kind) {
    AutomationTriggerKind.TIME -> "定时"
    AutomationTriggerKind.WIFI -> "Wi‑Fi"
    AutomationTriggerKind.BLUETOOTH -> "蓝牙"
    AutomationTriggerKind.GEOFENCE -> "围栏"
    AutomationTriggerKind.AQARA_SENSOR -> "传感器"
}