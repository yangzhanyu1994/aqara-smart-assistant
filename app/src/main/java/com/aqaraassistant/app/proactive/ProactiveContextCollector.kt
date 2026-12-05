package com.aqaraassistant.app.proactive

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.aqaraassistant.app.storage.LocalPreferencesStore
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

object ProactiveContextCollector {

    fun capture(context: Context, atMs: Long = System.currentTimeMillis()): Triple<ProactiveContextSnapshot, Int, Int> {
        val zone = ZoneId.systemDefault()
        val zdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(atMs), zone)
        val weekday = zdt.dayOfWeek.value // 1=Mon
        val minuteOfDay = zdt.hour * 60 + zdt.minute
        val loc = LocalPreferencesStore(context).cachedHomeLocation()
        val snap = ProactiveContextSnapshot(
            wifiSsid = currentSsid(context),
            locationLabel = loc,
        )
        return Triple(snap, weekday, minuteOfDay)
    }

    fun snapshotWith(
        context: Context,
        atMs: Long = System.currentTimeMillis(),
        bluetoothAddress: String? = null,
        bluetoothName: String? = null,
    ): Triple<ProactiveContextSnapshot, Int, Int> {
        val zone = ZoneId.systemDefault()
        val zdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(atMs), zone)
        val weekday = zdt.dayOfWeek.value
        val minuteOfDay = zdt.hour * 60 + zdt.minute
        val snap = ProactiveContextSnapshot(
            wifiSsid = currentSsid(context),
            bluetoothAddress = bluetoothAddress,
            bluetoothName = bluetoothName,
            locationLabel = LocalPreferencesStore(context).cachedHomeLocation(),
        )
        return Triple(snap, weekday, minuteOfDay)
    }

    private fun currentSsid(context: Context): String? {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val raw = wm.connectionInfo?.ssid
        if (!raw.isNullOrBlank() && raw != "<unknown ssid>") return raw.trim('"')
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return null
            val caps = cm.getNetworkCapabilities(network) ?: return null
            val wifiInfo = caps.transportInfo as? WifiInfo
            return wifiInfo?.ssid?.trim('"')
        }
        return null
    }
}