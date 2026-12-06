package com.aqaraassistant.app.permissions

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

enum class AppPermissionKind {
    DefaultAssistant,
    Microphone,
    FineLocation,
    BackgroundLocation,
    Bluetooth,
    NearbyWifi,
    Overlay,
    Notifications,
    InstallPackages,
    ExactAlarm,
    BatteryOptimization,
    ReadCalendar,
    AutostartGuide,
}

data class AppPermissionRow(
    val kind: AppPermissionKind,
    val granted: Boolean,
)

object AppPermissionStatus {

    fun isDefaultAssistant(context: Context): Boolean {
        val role = context.getSystemService(RoleManager::class.java) ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            role.isRoleAvailable(RoleManager.ROLE_ASSISTANT) &&
                role.isRoleHeld(RoleManager.ROLE_ASSISTANT)
        } else {
            false
        }
    }

    fun hasMicrophone(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun hasFineLocation(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun hasCoarseLocation(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun hasBackgroundLocation(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            hasFineLocation(context) || hasCoarseLocation(context)
        }

    fun hasBluetooth(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            hasBluetoothConnect(context) && hasBluetoothScan(context)
        } else {
            true
        }

    fun hasBluetoothConnect(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    fun hasBluetoothScan(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    fun hasNearbyWifi(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    /** Wi‑Fi SSID automation also needs location on modern Android. */
    fun hasWifiAutomationPermissions(context: Context): Boolean =
        hasNearbyWifi(context) && (hasFineLocation(context) || hasCoarseLocation(context))

    fun canDrawOverlays(context: Context): Boolean =
        Settings.canDrawOverlays(context)

    fun hasPostNotificationsRuntime(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    /** App notifications enabled (channel master switch + runtime grant on Android 13+). */
    fun notificationsEnabled(context: Context): Boolean {
        val enabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            enabled && hasPostNotificationsRuntime(context)
        } else {
            enabled
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    fun canScheduleExactAlarms(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarm = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
            alarm.canScheduleExactAlarms()
        } else {
            true
        }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun hasReadCalendar(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    fun autostartAssumedConfigured(): Boolean = false

    fun allRows(context: Context): List<AppPermissionRow> = listOf(
        AppPermissionRow(AppPermissionKind.DefaultAssistant, isDefaultAssistant(context)),
        AppPermissionRow(AppPermissionKind.Microphone, hasMicrophone(context)),
        AppPermissionRow(AppPermissionKind.FineLocation, hasFineLocation(context) || hasCoarseLocation(context)),
        AppPermissionRow(AppPermissionKind.BackgroundLocation, hasBackgroundLocation(context)),
        AppPermissionRow(AppPermissionKind.Bluetooth, hasBluetooth(context)),
        AppPermissionRow(AppPermissionKind.NearbyWifi, hasWifiAutomationPermissions(context)),
        AppPermissionRow(AppPermissionKind.Overlay, canDrawOverlays(context)),
        AppPermissionRow(AppPermissionKind.Notifications, notificationsEnabled(context)),
        AppPermissionRow(AppPermissionKind.InstallPackages, canRequestPackageInstalls(context)),
        AppPermissionRow(AppPermissionKind.ExactAlarm, canScheduleExactAlarms(context)),
        AppPermissionRow(AppPermissionKind.BatteryOptimization, isIgnoringBatteryOptimizations(context)),
        AppPermissionRow(AppPermissionKind.ReadCalendar, hasReadCalendar(context)),
    )

    fun settingsIntent(context: Context, kind: AppPermissionKind): Intent = when (kind) {
        AppPermissionKind.DefaultAssistant -> Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        AppPermissionKind.Microphone,
        AppPermissionKind.FineLocation,
        AppPermissionKind.BackgroundLocation,
        AppPermissionKind.Bluetooth,
        AppPermissionKind.NearbyWifi,
        AppPermissionKind.ReadCalendar,
        -> appDetails(context)
        AppPermissionKind.Overlay -> Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        AppPermissionKind.Notifications -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            appDetails(context)
        }
        AppPermissionKind.InstallPackages -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            appDetails(context)
        }
        AppPermissionKind.ExactAlarm -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            appDetails(context)
        }
        AppPermissionKind.BatteryOptimization -> Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}"),
        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        AppPermissionKind.AutostartGuide -> appDetails(context)
    }

    private fun appDetails(context: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}