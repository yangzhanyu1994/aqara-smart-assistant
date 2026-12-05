package com.aqaraassistant.app.automation.runtime

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.aqaraassistant.app.automation.AutomationConditionKind
import com.aqaraassistant.app.automation.AutomationRuleCompat
import com.aqaraassistant.app.automation.AutomationRuleLogic
import com.aqaraassistant.app.automation.AutomationRuleStore
import com.aqaraassistant.app.automation.AutomationStateContext

class AutomationBluetoothReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        val address = device?.address ?: return
        val onConnect = action == BluetoothDevice.ACTION_ACL_CONNECTED
        val store = AutomationRuleStore(context)
        val state = AutomationStateContext(
            wifiSsid = null,
            wifiConnected = false,
            bluetoothConnectedAddresses = if (onConnect) setOf(address) else emptySet(),
        )
        AutomationRuleMatchers.rulesWithConditionKind(store.rules(), AutomationConditionKind.BLUETOOTH)
            .forEach { (rule, index) ->
                val b = AutomationRuleCompat.resolvedConditions(rule)[index].bluetooth ?: return@forEach
                if (!b.deviceAddress.equals(address, true) || b.onConnect != onConnect) return@forEach
                if (!AutomationRuleLogic.shouldFireAfterEvent(rule, index, state = state)) return@forEach
                AutomationTriggerCoordinator.requestFire(context, rule.id)
            }
        if (onConnect) {
            com.aqaraassistant.app.proactive.runtime.ProactiveTriggerBridge.onTrigger(
                context,
                com.aqaraassistant.app.proactive.ProactiveTriggerKind.BLUETOOTH_CONNECTED,
                bluetoothAddress = address,
                bluetoothName = device?.let { safeBluetoothDeviceName(context, it) },
            )
        }
    }

    private fun safeBluetoothDeviceName(context: Context, device: BluetoothDevice): String? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        return try {
            device.name
        } catch (_: SecurityException) {
            null
        }
    }
}