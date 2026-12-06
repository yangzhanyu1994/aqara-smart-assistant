package com.aqaraassistant.app

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AndroidManifestPermissionsTest {

    @Test
    fun mergedManifestMustDeclareCriticalPermissions() {
        val manifest = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
        ).firstOrNull { it.isFile }
        assertTrue("manifest file missing", manifest != null)
        val xml = manifest!!.readText()
        val required = listOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.RECORD_AUDIO",
            "android.permission.SYSTEM_ALERT_WINDOW",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.REQUEST_INSTALL_PACKAGES",
            "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
            "android.permission.BLUETOOTH_CONNECT",
            "android.permission.BLUETOOTH_SCAN",
            "android.permission.NEARBY_WIFI_DEVICES",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.ACCESS_BACKGROUND_LOCATION",
            "android.permission.ACCESS_WIFI_STATE",
            "android.permission.SCHEDULE_EXACT_ALARM",
            "android.permission.USE_EXACT_ALARM",
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE",
            "android.permission.FOREGROUND_SERVICE_LOCATION",
            "android.permission.RECEIVE_BOOT_COMPLETED",
            "android.permission.READ_CALENDAR",
        )
        val missing = required.filterNot { xml.contains(it) }
        assertTrue("Missing manifest permissions: $missing", missing.isEmpty())
    }
}