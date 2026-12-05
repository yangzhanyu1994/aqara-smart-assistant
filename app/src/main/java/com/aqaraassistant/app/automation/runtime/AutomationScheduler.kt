package com.aqaraassistant.app.automation.runtime

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.aqaraassistant.app.automation.AutomationEvaluator
import com.aqaraassistant.app.automation.AutomationRuleStore
import com.aqaraassistant.app.automation.AutomationTriggerKind
import com.aqaraassistant.app.automation.LocalAutomationRule
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Calendar

object AutomationScheduler {

    fun rescheduleAll(context: Context) {
        val store = AutomationRuleStore(context)
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        // Cancel existing time alarms by re-registering unique request codes per rule id hash
        store.rules().filter { it.enabled && it.trigger.kind == AutomationTriggerKind.TIME }.forEach { rule ->
            scheduleTimeRule(context, alarm, rule)
        }
    }

    private fun scheduleTimeRule(context: Context, alarm: AlarmManager, rule: LocalAutomationRule) {
        val time = rule.trigger.time ?: return
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, time.hour)
            set(Calendar.MINUTE, time.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        val intent = Intent(context, AutomationAlarmReceiver::class.java).apply {
            putExtra(EXTRA_RULE_ID, rule.id)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            rule.id.hashCode(),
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

    fun onTimeAlarm(context: Context, ruleId: String) {
        val store = AutomationRuleStore(context)
        val rule = store.rules().firstOrNull { it.id == ruleId } ?: return
        if (!rule.enabled) return
        val time = rule.trigger.time ?: return
        val now = ZonedDateTime.now(ZoneId.systemDefault())
        if (!AutomationEvaluator.timeTriggerMatches(time, now)) return
        if (!AutomationEvaluator.constraintsMet(rule, now)) return
        if (!AutomationEvaluator.canFireAfterCooldown(rule)) return
        AutomationTriggerCoordinator.requestFire(context, rule.id)
        com.aqaraassistant.app.proactive.runtime.ProactiveRuntimeHooks.evaluateHabitWindow(context)
        rescheduleAll(context)
    }

    const val EXTRA_RULE_ID = "automation_rule_id"
}