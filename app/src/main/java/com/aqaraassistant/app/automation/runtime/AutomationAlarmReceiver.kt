package com.aqaraassistant.app.automation.runtime

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AutomationAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ruleId = intent.getStringExtra(AutomationScheduler.EXTRA_RULE_ID) ?: return
        val index = intent.getIntExtra(AutomationScheduler.EXTRA_CONDITION_INDEX, 0)
        AutomationScheduler.onTimeAlarm(context, ruleId, index)
    }
}