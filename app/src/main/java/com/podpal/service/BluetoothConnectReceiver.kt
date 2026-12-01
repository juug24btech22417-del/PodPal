package com.podpal.service

import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Wakes [PodMonitorService] immediately when AirPods connect over classic
 * Bluetooth (A2DP / Headset / ACL) so the app & notification update right away
 * instead of waiting for the next background scan cycle.
 */
class BluetoothConnectReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val connected = when (action) {
            BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
            -> intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) == BluetoothProfile.STATE_CONNECTED
            BluetoothDevice.ACTION_ACL_CONNECTED -> true
            else -> false
        }
        if (!connected) return

        try {
            PodMonitorService.kick(context)
        } catch (_: Exception) {
        }
    }
}
