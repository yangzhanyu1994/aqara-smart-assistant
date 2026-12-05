package com.aqaraassistant.app.automation.runtime

import android.content.Context
import com.aqaraassistant.app.automation.AutomationEvaluator
import com.aqaraassistant.app.automation.AutomationRuleStore
import com.aqaraassistant.app.automation.AutomationTriggerKind

object SensorPollLogic {

    suspend fun runOnce(context: Context) {
        val store = AutomationRuleStore(context)
        val rules = store.rules().filter {
            it.enabled && it.trigger.kind == AutomationTriggerKind.AQARA_SENSOR
        }
        if (rules.isEmpty()) return
        val handler = AutomationRuntimeBridge.handler ?: return
        for (rule in rules) {
            val sensor = rule.trigger.sensor ?: continue
            val attrs = handler.readSensorAttributes(sensor.endpointId) ?: continue
            val snapshot = AutomationEvaluator.sensorSnapshot(attrs)
            val prev = rule.lastSensorSnapshot?.let { parseSnapshot(it) }
            if (!AutomationEvaluator.evaluateSensorCondition(sensor, attrs, prev)) continue
            if (!AutomationEvaluator.constraintsMet(rule)) continue
            if (!AutomationEvaluator.canFireAfterCooldown(rule)) continue
            if (!AutomationEvaluator.sensorValueChangedEnough(rule, snapshot)) continue
            store.markTriggered(rule.id, System.currentTimeMillis(), snapshot)
            val msg = handler.executeRule(rule)
            AutomationNotificationHelper.showExecution(context, rule.name, msg)
            com.aqaraassistant.app.proactive.runtime.ProactiveTriggerBridge.onTrigger(
                context,
                com.aqaraassistant.app.proactive.ProactiveTriggerKind.SENSOR_ACTIVITY,
            )
        }
    }

    private fun parseSnapshot(raw: String): Map<String, String> =
        raw.split("|").mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) null else part.substring(0, idx) to part.substring(idx + 1)
        }.toMap()
}