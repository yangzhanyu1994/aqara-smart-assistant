package com.aqaraassistant.app.automation.runtime

import android.content.Context
import com.aqaraassistant.app.automation.AutomationConditionKind
import com.aqaraassistant.app.automation.AutomationEvaluator
import com.aqaraassistant.app.automation.AutomationRuleCompat
import com.aqaraassistant.app.automation.AutomationRuleLogic
import com.aqaraassistant.app.automation.AutomationRuleStore
import com.aqaraassistant.app.automation.AutomationStateContext

object SensorPollLogic {

    suspend fun runOnce(context: Context) {
        val store = AutomationRuleStore(context)
        val handler = AutomationRuntimeBridge.handler ?: return
        AutomationRuleMatchers.rulesWithConditionKind(store.rules(), AutomationConditionKind.AQARA_SENSOR)
            .forEach { (rule, index) ->
                val sensor = AutomationRuleCompat.resolvedConditions(rule)[index].sensor ?: return@forEach
                val attrs = handler.readSensorAttributes(sensor.endpointId) ?: return@forEach
                val snapshot = AutomationEvaluator.sensorSnapshot(attrs)
                val prev = rule.lastSensorSnapshot?.let { parseSnapshot(it) }
                if (!AutomationEvaluator.evaluateSensorCondition(sensor, attrs, prev)) return@forEach
                val state = AutomationStateContext(
                    wifiSsid = null,
                    wifiConnected = false,
                    sensorAttributesByEndpoint = mapOf(sensor.endpointId to attrs),
                )
                if (!AutomationRuleLogic.shouldFireAfterEvent(rule, index, state = state)) return@forEach
                if (!AutomationEvaluator.sensorValueChangedEnough(rule, snapshot)) return@forEach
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