package com.aqaraassistant.app.automation

import java.util.UUID

/** UI draft for the v1.0.4 full-screen automation editor (当 / 且 / 就). */
data class AutomationEditorDraft(
    val ruleId: String = UUID.randomUUID().toString(),
    var name: String = "",
    var enabled: Boolean = true,
    var executeOnce: Boolean = false,
    var triggerLogic: AutomationConstraintLogic = AutomationConstraintLogic.AND,
    val triggers: MutableList<ManualAutomationForm.ConditionLine> = mutableListOf(),
    val states: MutableList<ManualAutomationForm.ConditionLine> = mutableListOf(),
    val actions: MutableList<ManualAutomationForm.ActionLine> = mutableListOf(),
    var addressLabelForGeofence: String = "",
) {
    fun canSave(): Boolean = triggers.isNotEmpty() && actions.isNotEmpty() && name.isNotBlank()

    fun toFormInput(): ManualAutomationForm.Input {
        val autoName = name.trim().ifBlank { suggestName() }
        return ManualAutomationForm.Input(
            name = autoName,
            existingId = ruleId,
            enabled = enabled,
            conditionLogic = triggerLogic,
            conditions = triggers.toList() + states.toList(),
            actions = actions.toList(),
        )
    }

    fun suggestName(): String {
        val t = triggers.firstOrNull()?.let { AutomationEditorSummaries.conditionSummary(it) }.orEmpty()
        val a = actions.firstOrNull()?.let { AutomationEditorSummaries.actionSummary(it) }.orEmpty()
        return listOf(t, a).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "新自动化" }
    }

    companion object {
        fun fromRule(rule: LocalAutomationRule): AutomationEditorDraft {
            val input = ManualAutomationForm.fromRule(rule)
            val (triggers, states) = splitConditions(input.conditions)
            return AutomationEditorDraft(
                ruleId = rule.id,
                name = rule.name,
                enabled = rule.enabled,
                executeOnce = rule.executeOnce,
                triggerLogic = input.conditionLogic,
                triggers = triggers.toMutableList(),
                states = states.toMutableList(),
                actions = input.actions.toMutableList(),
            )
        }

        fun emptyPhone(): AutomationEditorDraft = AutomationEditorDraft(
            actions = mutableListOf(ManualAutomationForm.ActionLine(type = ManualAutomationForm.ActionType.DEVICE)),
        )

        fun splitConditions(
            all: List<ManualAutomationForm.ConditionLine>,
        ): Pair<List<ManualAutomationForm.ConditionLine>, List<ManualAutomationForm.ConditionLine>> {
            val triggers = mutableListOf<ManualAutomationForm.ConditionLine>()
            val states = mutableListOf<ManualAutomationForm.ConditionLine>()
            all.forEach { line ->
                if (line.type in STATE_TYPES) states += line else triggers += line
            }
            return triggers to states
        }

        private val STATE_TYPES = setOf(
            ManualAutomationForm.ConditionType.TIME_WINDOW,
            ManualAutomationForm.ConditionType.WEEKDAY,
        )
    }
}

object AutomationEditorSummaries {
    fun conditionSummary(line: ManualAutomationForm.ConditionLine): String = when (line.type) {
        ManualAutomationForm.ConditionType.TIME ->
            "定时 ${line.timeText}" + if (line.weekdayMask.isNotEmpty()) "（星期）" else ""
        ManualAutomationForm.ConditionType.TIME_WINDOW ->
            "时段 ${line.windowStart}–${line.windowEnd}"
        ManualAutomationForm.ConditionType.WEEKDAY -> "星期 ${line.weekdayMask.sorted().joinToString()}"
        ManualAutomationForm.ConditionType.WIFI ->
            "Wi‑Fi「${line.wifiSsid}」${if (line.wifiOnConnect) "连接" else "断开"}"
        ManualAutomationForm.ConditionType.BLUETOOTH ->
            "蓝牙 ${line.btName.ifBlank { line.btAddress }} ${if (line.btOnConnect) "连接" else "断开"}"
        ManualAutomationForm.ConditionType.GEOFENCE ->
            "位置${if (line.geoOnEnter) "进入" else "离开"} ${line.geoRadius}m"
        ManualAutomationForm.ConditionType.AQARA_SENSOR ->
            "传感器 ${line.sensorName.ifBlank { line.sensorEndpoint }} ${line.sensorOperator.name} ${line.sensorThreshold}"
    }

    fun actionSummary(line: ManualAutomationForm.ActionLine): String = when (line.type) {
        ManualAutomationForm.ActionType.DEVICE ->
            "${line.deviceQuery} ${if (line.powerOn) "开" else "关"}"
        ManualAutomationForm.ActionType.SCENE -> "场景 ${line.sceneName.ifBlank { line.sceneId }}"
        ManualAutomationForm.ActionType.SPEAK -> "播报 ${line.speakText.take(12)}"
        ManualAutomationForm.ActionType.NOTIFY -> "通知 ${line.notifyTitle.ifBlank { line.notifyBody }.take(12)}"
        ManualAutomationForm.ActionType.DELAY -> "延时 ${line.delayMinutes}分${line.delaySeconds}秒"
    }
}