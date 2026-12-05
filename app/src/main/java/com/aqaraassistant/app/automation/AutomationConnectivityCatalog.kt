package com.aqaraassistant.app.automation

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat

data class BluetoothDeviceOption(val address: String, val name: String)

data class WifiNetworkOption(val ssid: String, val label: String)

object AutomationConnectivityCatalog {

    fun bondedBluetoothDevices(context: Context): List<BluetoothDeviceOption> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return emptyList()
        }
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return emptyList()
        val adapter = manager.adapter ?: return emptyList()
        return try {
            adapter.bondedDevices.orEmpty().mapNotNull { device ->
                val address = device.address ?: return@mapNotNull null
                val name = try {
                    device.name
                } catch (_: SecurityException) {
                    null
                }.orEmpty()
                BluetoothDeviceOption(address, name.ifBlank { address })
            }.sortedBy { it.name.lowercase() }
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    fun wifiOptions(context: Context, manualSsid: String = ""): List<WifiNetworkOption> {
        val list = linkedMapOf<String, WifiNetworkOption>()
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val current = wm.connectionInfo?.ssid?.trim('"')?.takeIf {
            it.isNotBlank() && !it.equals("<unknown ssid>", true)
        }
        current?.let { list[it] = WifiNetworkOption(it, "当前：$it") }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Scan results need location; skip when unavailable.
        } else if (
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_WIFI_STATE) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            @Suppress("DEPRECATION")
            runCatching { wm.configuredNetworks }.getOrNull()?.forEach { cfg ->
                val raw = cfg.SSID?.trim('"').orEmpty()
                if (raw.isNotBlank()) list.putIfAbsent(raw, WifiNetworkOption(raw, raw))
            }
        }
        manualSsid.trim().takeIf { it.isNotEmpty() }?.let { list[it] = WifiNetworkOption(it, it) }
        return list.values.toList()
    }

    fun hasBluetoothPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
}