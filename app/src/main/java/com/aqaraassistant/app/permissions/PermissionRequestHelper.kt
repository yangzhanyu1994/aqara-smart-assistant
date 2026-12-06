package com.aqaraassistant.app.permissions

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

object PermissionRequestHelper {

    const val AMAP_SECRET_KEY = "amap-web-service"

    fun runtimePermissions(kind: AppPermissionKind, context: Context): Array<String> = when (kind) {
        AppPermissionKind.Microphone -> arrayOf(Manifest.permission.RECORD_AUDIO)
        AppPermissionKind.FineLocation -> arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        AppPermissionKind.BackgroundLocation -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        } else {
            emptyArray()
        }
        AppPermissionKind.Bluetooth -> when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> arrayOf(
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN,
            )
            else -> emptyArray()
        }
        AppPermissionKind.NearbyWifi -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            buildList {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
                if (!AppPermissionStatus.hasFineLocation(context)) {
                    add(Manifest.permission.ACCESS_FINE_LOCATION)
                    add(Manifest.permission.ACCESS_COARSE_LOCATION)
                }
            }.toTypedArray()
        } else {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            )
        }
        AppPermissionKind.Notifications -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            emptyArray()
        }
        AppPermissionKind.ReadCalendar -> arrayOf(Manifest.permission.READ_CALENDAR)
        else -> emptyArray()
    }

    fun usesRuntimeRequest(kind: AppPermissionKind, context: Context): Boolean =
        runtimePermissions(kind, context).isNotEmpty()

    fun allGranted(context: Context, permissions: Array<String>): Boolean =
        permissions.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }

    fun shouldRedirectToSettings(
        activity: Activity,
        permissions: Array<String>,
        askedBefore: Boolean,
    ): Boolean {
        if (permissions.isEmpty()) return false
        if (allGranted(activity, permissions)) return false
        val anyBlocked = permissions.any { perm ->
            ContextCompat.checkSelfPermission(activity, perm) != PackageManager.PERMISSION_GRANTED &&
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, perm)
        }
        return askedBefore && anyBlocked
    }
}