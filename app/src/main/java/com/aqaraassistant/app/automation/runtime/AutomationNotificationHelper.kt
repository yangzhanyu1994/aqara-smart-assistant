package com.aqaraassistant.app.automation.runtime

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import com.aqaraassistant.app.R

object AutomationNotificationHelper {
    private const val CHANNEL_ID = "aqara_automation"
    private const val CHANNEL_SERVICE = "aqara_automation_service"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "自动化", NotificationManager.IMPORTANCE_DEFAULT),
        )
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL_SERVICE, "自动化后台", NotificationManager.IMPORTANCE_LOW),
        )
    }

    fun serviceNotification(context: Context) =
        NotificationCompat.Builder(context, CHANNEL_SERVICE)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle(context.getString(R.string.automation_service_title))
            .setContentText(context.getString(R.string.automation_service_body))
            .setOngoing(true)
            .build()

    fun showExecution(context: Context, ruleName: String, detail: String) {
        ensureChannels(context)
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        mgr.notify(
            ruleName.hashCode(),
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentTitle(ruleName)
                .setContentText(detail.take(200))
                .setAutoCancel(true)
                .build(),
        )
    }

    fun showActionNotification(context: Context, title: String, body: String) {
        ensureChannels(context)
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        mgr.notify(
            (title + body).hashCode(),
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .build(),
        )
    }
}