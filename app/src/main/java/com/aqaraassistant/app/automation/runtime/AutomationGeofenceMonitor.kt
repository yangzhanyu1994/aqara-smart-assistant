package com.aqaraassistant.app.automation.runtime

import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import com.aqaraassistant.app.automation.AutomationConditionKind
import com.aqaraassistant.app.automation.AutomationEvaluator
import com.aqaraassistant.app.automation.AutomationRuleCompat
import com.aqaraassistant.app.automation.AutomationRuleLogic
import com.aqaraassistant.app.automation.AutomationRuleStore
import com.aqaraassistant.app.automation.AutomationStateContext

object AutomationGeofenceMonitor : LocationListener {
    private var started = false
    private var appContext: Context? = null
    private val lastInsideByRule = mutableMapOf<String, Boolean>()

    fun attachContext(context: Context) {
        appContext = context.applicationContext
    }

    fun start(context: Context) {
        attachContext(context)
        if (started) return
        val rules = AutomationRuleStore(context).rules().filter { it.enabled }
        if (!AutomationRuleMatchers.rulesWithConditionKind(rules, AutomationConditionKind.GEOFENCE).any()) return
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { lm.isProviderEnabled(it) }
        if (providers.isEmpty()) return
        try {
            providers.forEach { provider ->
                lm.requestLocationUpdates(provider, 60_000L, 25f, this, Looper.getMainLooper())
            }
            started = true
        } catch (_: SecurityException) {
            // Awaiting location permission from settings UI.
        }
    }

    fun stop() {
        val ctx = appContext
        if (ctx != null && started) {
            val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            runCatching { lm.removeUpdates(this) }
        }
        started = false
        lastInsideByRule.clear()
    }

    override fun onLocationChanged(location: Location) {
        val context = appContext ?: return
        val store = AutomationRuleStore(context)
        val state = AutomationStateContext(
            wifiSsid = null,
            wifiConnected = false,
            latitude = location.latitude,
            longitude = location.longitude,
        )
        AutomationRuleMatchers.rulesWithConditionKind(store.rules(), AutomationConditionKind.GEOFENCE)
            .forEach { (rule, index) ->
                val g = AutomationRuleCompat.resolvedConditions(rule)[index].geofence ?: return@forEach
                val key = AutomationRuleLogic.geofenceConditionKey(rule.id, index)
                val dist = AutomationEvaluator.haversineMeters(
                    g.latitude,
                    g.longitude,
                    location.latitude,
                    location.longitude,
                )
                val inside = dist <= g.radiusMeters
                val was = lastInsideByRule[key]
                lastInsideByRule[key] = inside
                if (AutomationEvaluator.geofenceTriggered(g, location.latitude, location.longitude, was) &&
                    AutomationRuleLogic.shouldFireAfterEvent(rule, index, state = state)
                ) {
                    AutomationTriggerCoordinator.requestFire(context, rule.id)
                    if (g.onEnter && inside) {
                        com.aqaraassistant.app.proactive.runtime.ProactiveTriggerBridge.onTrigger(
                            context,
                            com.aqaraassistant.app.proactive.ProactiveTriggerKind.GEOFENCE_ENTER,
                        )
                    }
                }
            }
    }

    override fun onProviderDisabled(provider: String) = Unit
    override fun onProviderEnabled(provider: String) = Unit
    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
}