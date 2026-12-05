package com.aqaraassistant.app.automation.runtime

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.aqaraassistant.app.automation.AutomationRuleStore
import com.aqaraassistant.app.automation.AutomationTriggerKind

class AutomationBluetoothReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        val address = device?.address ?: return
        val onConnect = action == BluetoothDevice.ACTION_ACL_CONNECTED
        val store = AutomationRuleStore(context)
        store.rules().filter { rule ->
            rule.enabled &&
                rule.trigger.kind == AutomationTriggerKind.BLUETOOTH &&
                rule.trigger.bluetooth?.deviceAddress.equals(address, true) &&
                rule.trigger.bluetooth?.onConnect == onConnect
        }.forEach { rule ->
            AutomationTriggerCoordinator.requestFire(context, rule.id)
        }
        if (onConnect) {
            com.aqaraassistant.app.proactive.runtime.ProactiveTriggerBridge.onTrigger(
                context,
                com.aqaraassistant.app.proactive.ProactiveTriggerKind.BLUETOOTH_CONNECTED,
                bluetoothAddress = address,
                bluetoothName = device?.name,
            )
        }
    }
}