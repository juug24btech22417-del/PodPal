package com.podpal.service

import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Wakes [PodMonitorService] immediately when AirPods connect or disconnect over
 * classic Bluetooth (A2DP / Headset / ACL) so the popup, app, & notification
 * react right away.
 */
class BluetoothConnectReceiver : BroadcastReceiver() {

    @android.annotation.SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        when (action) {
            BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
            -> {
                val device = deviceFromIntent(intent)
                if (!isPodsDevice(device)) return
                val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                if (state == BluetoothProfile.STATE_CONNECTED) {
                    kick(context)
                } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                    disconnect(context)
                }
            }

            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                if (isPodsDevice(deviceFromIntent(intent))) kick(context)
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                if (isPodsDevice(deviceFromIntent(intent))) disconnect(context)
            }
            BluetoothAdapter.ACTION_STATE_CHANGED -> {
                val btState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)
                if (btState == BluetoothAdapter.STATE_OFF || btState == BluetoothAdapter.STATE_TURNING_OFF) {
                    disconnect(context)
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun deviceFromIntent(intent: Intent): BluetoothDevice? =
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }

    @android.annotation.SuppressLint("MissingPermission")
    private fun isPodsDevice(device: BluetoothDevice?): Boolean {
        val name = try {
            device?.name
        } catch (_: SecurityException) {
            null
        } ?: return false
        return name.contains("AirPods", ignoreCase = true) ||
            name.contains("Beats", ignoreCase = true)
    }

    private fun kick(context: Context) {
        try {
            PodMonitorService.kick(context)
        } catch (_: Exception) {
        }
    }

    private fun disconnect(context: Context) {
        try {
            PodMonitorService.disconnect(context)
        } catch (_: Exception) {
        }
    }
}
