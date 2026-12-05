package com.aqaraassistant.app.proactive.runtime

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.aqaraassistant.app.R
import com.aqaraassistant.app.proactive.ProactiveRecommendation

object ProactiveNotificationHelper {
    const val CHANNEL_ID = "aqara_proactive"
    const val EXTRA_REC_ID = "proactive_rec_id"
    const val ACTION_EXECUTE = "com.aqaraassistant.app.proactive.EXECUTE"
    const val ACTION_IGNORE = "com.aqaraassistant.app.proactive.IGNORE"
    const val ACTION_NEVER = "com.aqaraassistant.app.proactive.NEVER"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.proactive_channel_name), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    fun showRecommendation(context: Context, rec: ProactiveRecommendation) {
        ensureChannel(context)
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val id = rec.id.hashCode()
        mgr.notify(
            id,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentTitle(rec.title)
                .setContentText(rec.body.take(200))
                .setStyle(NotificationCompat.BigTextStyle().bigText(rec.body))
                .setAutoCancel(true)
                .addAction(0, context.getString(R.string.proactive_action_execute), actionIntent(context, ACTION_EXECUTE, rec.id, id))
                .addAction(0, context.getString(R.string.proactive_action_ignore), actionIntent(context, ACTION_IGNORE, rec.id, id))
                .addAction(0, context.getString(R.string.proactive_action_never), actionIntent(context, ACTION_NEVER, rec.id, id))
                .build(),
        )
    }

    fun cancel(context: Context, recId: String) {
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        mgr.cancel(recId.hashCode())
    }

    private fun actionIntent(context: Context, action: String, recId: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, ProactiveActionReceiver::class.java).apply {
            this.action = action
            putExtra(EXTRA_REC_ID, recId)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode + action.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}