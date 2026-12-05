package com.aqaraassistant.app.automation.runtime

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.aqaraassistant.app.automation.AutomationEvaluator
import com.aqaraassistant.app.automation.AutomationRuleStore
import com.aqaraassistant.app.automation.AutomationTriggerKind
import java.util.concurrent.TimeUnit

class SensorPollWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        SensorPollLogic.runOnce(applicationContext)
        return Result.success()
    }

    companion object {
        private const val UNIQUE = "aqara_sensor_poll"

        fun enqueue(context: Context, intervalSeconds: Int) {
            val minutes = (intervalSeconds / 60).coerceAtLeast(15).toLong()
            val request = PeriodicWorkRequestBuilder<SensorPollWorker>(minutes, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE)
        }
    }
}