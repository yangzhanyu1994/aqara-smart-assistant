package com.aqaraassistant.app.automation.runtime

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.aqaraassistant.app.automation.AutomationConditionKind
import com.aqaraassistant.app.automation.AutomationRuleCompat
import com.aqaraassistant.app.automation.AutomationRuleStore

object AutomationBootstrap {

    fun sync(context: Context) {
        val rules = AutomationRuleStore(context).rules()
        val enabled = rules.filter { it.enabled }
        AutomationScheduler.rescheduleAll(context)
        if (enabled.isEmpty()) {
            SensorPollWorker.cancel(context)
            context.stopService(Intent(context, AutomationForegroundService::class.java))
            AutomationGeofenceMonitor.attachContext(context)
            AutomationGeofenceMonitor.stop()
            return
        }
        val needsGeofence = enabled.any { rule ->
            AutomationRuleCompat.resolvedConditions(rule).any { it.kind == AutomationConditionKind.GEOFENCE }
        }
        AutomationNotificationHelper.ensureChannels(context)
        AutomationGeofenceMonitor.attachContext(context)
        if (needsGeofence) {
            AutomationGeofenceMonitor.start(context)
        } else {
            AutomationGeofenceMonitor.stop()
        }
        ContextCompat.startForegroundService(
            context,
            Intent(context, AutomationForegroundService::class.java),
        )
    }
}