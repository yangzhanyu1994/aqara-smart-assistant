package com.aqaraassistant.app.automation.runtime

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.aqaraassistant.app.automation.AutomationRuleStore

object AutomationBootstrap {

    fun sync(context: Context) {
        val rules = AutomationRuleStore(context).rules()
        val anyEnabled = rules.any { it.enabled }
        if (!anyEnabled) {
            SensorPollWorker.cancel(context)
            return
        }
        AutomationNotificationHelper.ensureChannels(context)
        AutomationScheduler.rescheduleAll(context)
        AutomationGeofenceMonitor.attachContext(context)
        ContextCompat.startForegroundService(
            context,
            Intent(context, AutomationForegroundService::class.java),
        )
    }
}