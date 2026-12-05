package com.aqaraassistant.app.proactive.runtime

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.aqaraassistant.app.MainActivity
import com.aqaraassistant.app.proactive.ProactiveStateStore

class ProactiveActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val recId = intent.getStringExtra(ProactiveNotificationHelper.EXTRA_REC_ID) ?: return
        val action = intent.action ?: return
        val store = ProactiveStateStore(context)
        val rec = store.activeRecommendations().firstOrNull { it.id == recId } ?: return
        ProactiveNotificationHelper.cancel(context, recId)
        when (action) {
            ProactiveNotificationHelper.ACTION_EXECUTE -> {
                val launch = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(MainActivity.EXTRA_PROACTIVE_EXECUTE_ID, recId)
                }
                context.startActivity(launch)
            }
            ProactiveNotificationHelper.ACTION_IGNORE -> {
                store.recordIgnore(rec.patternKey)
                store.saveActiveRecommendations(store.activeRecommendations().filterNot { it.id == recId })
            }
            ProactiveNotificationHelper.ACTION_NEVER -> {
                store.blockPattern(rec.patternKey)
                store.saveActiveRecommendations(store.activeRecommendations().filterNot { it.id == recId })
            }
        }
        ProactiveRuntimeHooks.refreshHomeCards(context)
    }
}