package com.aqaraassistant.app.proactive.runtime

import android.content.Context
import com.aqaraassistant.app.proactive.OperationLogStore
import com.aqaraassistant.app.proactive.ProactiveContextCollector
import com.aqaraassistant.app.proactive.ProactiveIntelligencePrefs
import com.aqaraassistant.app.proactive.ProactivePatternMiner
import com.aqaraassistant.app.proactive.ProactiveRateLimiter
import com.aqaraassistant.app.proactive.ProactiveRecommendationEngine
import com.aqaraassistant.app.proactive.ProactiveStateStore
import com.aqaraassistant.app.proactive.ProactiveTriggerKind
import com.aqaraassistant.app.proactive.toCard
import com.aqaraassistant.app.storage.LocalPreferencesStore
import com.aqaraassistant.app.storage.MemoryGraphStore

object ProactiveTriggerBridge {

    fun onTrigger(
        context: Context,
        trigger: ProactiveTriggerKind,
        bluetoothAddress: String? = null,
        bluetoothName: String? = null,
    ) {
        val app = context.applicationContext
        val prefs = LocalPreferencesStore(app).proactiveIntelligencePrefs()
        if (!prefs.enabled) return
        val stateStore = ProactiveStateStore(app)
        val ledger = stateStore.pushLedger()
        val (snap, weekday, minuteOfDay) = if (bluetoothAddress != null || bluetoothName != null) {
            ProactiveContextCollector.snapshotWith(app, bluetoothAddress = bluetoothAddress, bluetoothName = bluetoothName)
        } else {
            ProactiveContextCollector.capture(app)
        }
        val patterns = ProactivePatternMiner.mine(
            OperationLogStore(app).entries(),
            minCount = prefs.minPatternCount,
            minConfidence = prefs.minConfidence,
        )
        val rec = ProactiveRecommendationEngine.pickRecommendation(
            patterns = patterns,
            trigger = trigger,
            weekday = weekday,
            minuteOfDay = minuteOfDay,
            context = snap,
            feedbackPenalty = stateStore::feedbackPenalty,
            memoryTriples = MemoryGraphStore(app).triples(),
            prefs = prefs,
        ) ?: return
        if (!ProactiveRateLimiter.canOfferRecommendation(prefs, ledger, stateStore.feedbackPenalty(rec.patternKey))) {
            return
        }
        val active = stateStore.activeRecommendations()
        if (active.any { it.patternKey == rec.patternKey }) return
        val merged = (listOf(rec) + active).take(6)
        stateStore.saveActiveRecommendations(merged)
        stateStore.savePushLedger(ProactiveRateLimiter.recordPush(ledger))
        ProactiveNotificationHelper.showRecommendation(app, rec)
        ProactiveRuntimeHooks.refreshHomeCards(app)
    }
}

object ProactiveRuntimeHooks {
    @Volatile
    var homeCardCallback: ((List<com.aqaraassistant.app.proactive.ProactiveRecommendationCard>) -> Unit)? = null

    fun refreshHomeCards(context: Context) {
        val cards = ProactiveStateStore(context).activeRecommendations().map { it.toCard() }
        homeCardCallback?.invoke(cards)
    }

    fun evaluateHabitWindow(context: Context) {
        val app = context.applicationContext
        val state = ProactiveStateStore(app)
        val now = System.currentTimeMillis()
        if (now - state.lastHabitProbeAtMs() < 10 * 60 * 1000L) return
        state.markHabitProbe(now)
        ProactiveTriggerBridge.onTrigger(app, ProactiveTriggerKind.HABIT_TIME)
    }
}