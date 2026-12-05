package com.aqaraassistant.app.automation.runtime

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.aqaraassistant.app.automation.AutomationConditionKind
import com.aqaraassistant.app.automation.AutomationRuleCompat
import com.aqaraassistant.app.automation.AutomationRuleLogic
import com.aqaraassistant.app.automation.AutomationRuleStore
import com.aqaraassistant.app.automation.AutomationStateContext

object AutomationWifiMonitor {
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var lastSsid: String? = null

    fun start(context: Context) {
        if (callback != null) return
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                onNetworkChange(context, connected = true)
            }

            override fun onLost(network: Network) {
                onNetworkChange(context, connected = false)
            }
        }
        callback = cb
        try {
            cm.registerDefaultNetworkCallback(cb)
        } catch (_: Exception) {
            cm.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .build(),
                cb,
            )
        }
    }

    fun stop() {
        callback = null
        lastSsid = null
    }

    private fun onNetworkChange(context: Context, connected: Boolean) {
        val ssid = currentSsid(context)?.trim('"') ?: return
        val prev = lastSsid
        lastSsid = if (connected) ssid else null
        val store = AutomationRuleStore(context)
        val state = AutomationStateContext(wifiSsid = if (connected) ssid else null, wifiConnected = connected)
        AutomationRuleMatchers.rulesWithConditionKind(store.rules(), AutomationConditionKind.WIFI).forEach { (rule, index) ->
            val t = AutomationRuleCompat.resolvedConditions(rule)[index].wifi ?: return@forEach
            if (!t.ssid.equals(ssid, ignoreCase = true)) return@forEach
            val edge = (t.onConnect && connected) || (!t.onConnect && !connected && prev?.equals(t.ssid, true) == true)
            if (!edge) return@forEach
            if (!AutomationRuleLogic.shouldFireAfterEvent(rule, index, state = state)) return@forEach
            AutomationTriggerCoordinator.requestFire(context, rule.id)
        }
        if (connected) {
            com.aqaraassistant.app.proactive.runtime.ProactiveTriggerBridge.onTrigger(
                context,
                com.aqaraassistant.app.proactive.ProactiveTriggerKind.WIFI_CONNECTED,
            )
        }
    }

    private fun currentSsid(context: Context): String? {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val info: WifiInfo? = wm.connectionInfo
        val raw = info?.ssid
        if (!raw.isNullOrBlank() && raw != "<unknown ssid>") return raw
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return null
            val caps = cm.getNetworkCapabilities(network) ?: return null
            val wifiInfo = caps.transportInfo as? WifiInfo
            return wifiInfo?.ssid
        }
        return null
    }
}