package com.aqaraassistant.app.automation.runtime

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.aqaraassistant.app.automation.AutomationRuleStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AutomationForegroundService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var sensorLoopJob: kotlinx.coroutines.Job? = null

    override fun onCreate() {
        super.onCreate()
        AutomationNotificationHelper.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, AutomationNotificationHelper.serviceNotification(this))
        val ruleId = intent?.getStringExtra(EXTRA_RULE_ID)
        if (ruleId != null) {
            scope.launch {
                AutomationTriggerCoordinator.tryFireRule(this@AutomationForegroundService, ruleId)
                stopSelf(startId)
            }
        } else {
            AutomationWifiMonitor.start(this)
            AutomationGeofenceMonitor.start(this)
            val intervalSec = AutomationRuleStore(this).runtimeConfig().sensorPollIntervalSeconds
            SensorPollWorker.enqueue(this, intervalSec)
            sensorLoopJob?.cancel()
            sensorLoopJob = scope.launch(Dispatchers.IO) {
                while (isActive) {
                    SensorPollLogic.runOnce(this@AutomationForegroundService)
                    com.aqaraassistant.app.proactive.runtime.ProactiveRuntimeHooks
                        .evaluateHabitWindow(this@AutomationForegroundService)
                    delay(intervalSec.coerceIn(30, 600) * 1000L)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        sensorLoopJob?.cancel()
        AutomationWifiMonitor.stop()
        AutomationGeofenceMonitor.stop()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val EXTRA_RULE_ID = "rule_id"
        private const val NOTIFICATION_ID = 4102
    }
}