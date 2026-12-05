package com.aqaraassistant.app.automation.runtime

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.aqaraassistant.app.automation.AutomationEvaluator
import com.aqaraassistant.app.automation.AutomationRuleStore
import com.aqaraassistant.app.automation.LocalAutomationRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object AutomationTriggerCoordinator {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun requestFire(context: Context, ruleId: String) {
        ContextCompat.startForegroundService(
            context,
            Intent(context, AutomationForegroundService::class.java).apply {
                putExtra(AutomationForegroundService.EXTRA_RULE_ID, ruleId)
            },
        )
    }

    fun tryFireRule(context: Context, ruleId: String, sensorSnapshot: String? = null) {
        val store = AutomationRuleStore(context)
        val rule = store.rules().firstOrNull { it.id == ruleId } ?: return
        if (!rule.enabled) return
        if (!AutomationEvaluator.constraintsMet(rule)) return
        if (!AutomationEvaluator.canFireAfterCooldown(rule)) return
        if (sensorSnapshot != null && !AutomationEvaluator.sensorValueChangedEnough(rule, sensorSnapshot)) return
        store.markTriggered(rule.id, System.currentTimeMillis(), sensorSnapshot)
        scope.launch {
            val handler = AutomationRuntimeBridge.handler
            val msg = handler?.executeRule(rule) ?: "执行器未就绪"
            AutomationNotificationHelper.showExecution(context, rule.name, msg)
        }
    }

    fun enabledRules(context: Context): List<LocalAutomationRule> =
        AutomationRuleStore(context).rules().filter { it.enabled }
}