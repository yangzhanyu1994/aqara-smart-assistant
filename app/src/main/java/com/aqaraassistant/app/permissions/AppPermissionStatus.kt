package com.aqaraassistant.app.permissions

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

enum class AppPermissionKind {
    DefaultAssistant,
    Microphone,
    Overlay,
    Notifications,
    InstallPackages,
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

    fun canDrawOverlays(context: Context): Boolean =
        Settings.canDrawOverlays(context)

    fun hasPostNotifications(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    fun canRequestPackageInstalls(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    fun allRows(context: Context): List<AppPermissionRow> = listOf(
        AppPermissionRow(AppPermissionKind.DefaultAssistant, isDefaultAssistant(context)),
        AppPermissionRow(AppPermissionKind.Microphone, hasMicrophone(context)),
        AppPermissionRow(AppPermissionKind.Overlay, canDrawOverlays(context)),
        AppPermissionRow(AppPermissionKind.Notifications, hasPostNotifications(context)),
        AppPermissionRow(AppPermissionKind.InstallPackages, canRequestPackageInstalls(context)),
    )

    fun settingsIntent(context: Context, kind: AppPermissionKind): Intent = when (kind) {
        AppPermissionKind.DefaultAssistant -> Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        AppPermissionKind.Microphone -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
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
    }

    private fun appDetails(context: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}