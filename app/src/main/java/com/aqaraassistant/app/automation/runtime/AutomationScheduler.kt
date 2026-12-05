package com.aqaraassistant.app.automation.runtime

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.aqaraassistant.app.automation.AutomationConditionKind
import com.aqaraassistant.app.automation.AutomationRuleCompat
import com.aqaraassistant.app.automation.AutomationRuleLogic
import com.aqaraassistant.app.automation.AutomationRuleStore
import com.aqaraassistant.app.automation.AutomationStateContext
import com.aqaraassistant.app.automation.LocalAutomationRule
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Calendar

object AutomationScheduler {

    fun rescheduleAll(context: Context) {
        val store = AutomationRuleStore(context)
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        store.rules().forEach { rule ->
            AutomationRuleCompat.resolvedConditions(rule).forEachIndexed { index, c ->
                if (c.kind == AutomationConditionKind.TIME) {
                    cancelTimeCondition(context, alarm, rule.id, index)
                }
            }
        }
        store.rules().filter { it.enabled }.forEach { rule ->
            AutomationRuleCompat.resolvedConditions(rule).forEachIndexed { index, c ->
                if (c.kind == AutomationConditionKind.TIME && c.time != null) {
                    scheduleTimeCondition(context, alarm, rule, index, c.time)
                }
            }
        }
    }

    private fun cancelTimeCondition(context: Context, alarm: AlarmManager, ruleId: String, conditionIndex: Int) {
        val intent = Intent(context, AutomationAlarmReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            (ruleId + "#$conditionIndex").hashCode(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        pi?.let { alarm.cancel(it) }
    }

    private fun scheduleTimeCondition(
        context: Context,
        alarm: AlarmManager,
        rule: LocalAutomationRule,
        conditionIndex: Int,
        time: com.aqaraassistant.app.automation.AutomationTimeTrigger,
    ) {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, time.hour)
            set(Calendar.MINUTE, time.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        val intent = Intent(context, AutomationAlarmReceiver::class.java).apply {
            putExtra(EXTRA_RULE_ID, rule.id)
            putExtra(EXTRA_CONDITION_INDEX, conditionIndex)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            (rule.id + "#$conditionIndex").hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarm.canScheduleExactAlarms()) {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
            } else {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
            }
        } catch (_: SecurityException) {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
        }
    }

    fun onTimeAlarm(context: Context, ruleId: String, conditionIndex: Int = 0) {
        val store = AutomationRuleStore(context)
        val rule = store.rules().firstOrNull { it.id == ruleId } ?: return
        if (!rule.enabled) return
        val now = ZonedDateTime.now(ZoneId.systemDefault())
        val cond = AutomationRuleCompat.resolvedConditions(rule).getOrNull(conditionIndex)
        val time = cond?.time
        if (cond?.kind != AutomationConditionKind.TIME || time == null) return
        if (!com.aqaraassistant.app.automation.AutomationEvaluator.timeTriggerMatches(time, now)) return
        val state = AutomationStateContext(null, false)
        if (!AutomationRuleLogic.shouldFireAfterEvent(rule, conditionIndex, now, state)) return
        AutomationTriggerCoordinator.requestFire(context, rule.id)
        com.aqaraassistant.app.proactive.runtime.ProactiveRuntimeHooks.evaluateHabitWindow(context)
        rescheduleAll(context)
    }

    const val EXTRA_RULE_ID = "automation_rule_id"
    const val EXTRA_CONDITION_INDEX = "automation_condition_index"
}