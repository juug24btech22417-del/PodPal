package com.podpal.core.l2cap

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.util.Log
import java.io.IOException

/**
 * Creates BR/EDR L2CAP sockets for connecting to devices like AirPods over AAP (PSM 0x1001).
 *
 * Notice: AAP operates on Classic BR/EDR L2CAP, NOT BLE L2CAP CoC!
 * Android 10+'s public `BluetoothDevice.createInsecureL2capChannel` is strictly for BLE L2CAP CoC
 * (TYPE_L2CAP_LE = 4), which AirPods do not use for AAP.
 *
 * Strategies:
 * 1. Public API via BluetoothSocketSettings (API 37+ / Android 15 QPR2+) with TYPE_L2CAP = 3
 * 2. Hidden API `createInsecureL2capSocket` (TYPE_L2CAP = 3) via reflection + HiddenApiBypass
 * 3. Hidden API `createL2capSocket` (secure fallback) via reflection + HiddenApiBypass
 */
class L2capSocketFactory {

    companion object {
        private const val TAG = "PodPalL2cap"
        private const val TYPE_L2CAP = 3
    }

    @SuppressLint("MissingPermission")
    fun createSocket(device: BluetoothDevice, psm: Int): Pair<BluetoothSocket, String> {
        require(psm > 0) { "Invalid PSM: $psm" }

        val failures = mutableListOf<String>()

        // Strategy 1: Public API via BluetoothSocketSettings (API 37+)
        try {
            tryPublicApi(device, psm)?.let { socket ->
                Log.i(TAG, "Socket created via public BluetoothSocketSettings API")
                return socket to "BluetoothSocketSettings"
            }
            failures += "BluetoothSocketSettings: not available"
        } catch (e: Throwable) {
            val msg = describe(e)
            Log.d(TAG, "BluetoothSocketSettings failed: $msg")
            failures += "BluetoothSocketSettings: $msg"
        }

        // Strategy 2: Hidden API createInsecureL2capSocket via HiddenApiBypass
        try {
            val socket = createViaHiddenApi(device, psm, insecure = true)
            Log.i(TAG, "Socket created via hidden createInsecureL2capSocket + HiddenApiBypass")
            return socket to "hidden insecure L2CAP"
        } catch (e: Throwable) {
            val msg = describe(e)
            Log.w(TAG, "createInsecureL2capSocket failed: $msg", e)
            failures += "createInsecureL2capSocket: $msg"
        }

        // Strategy 3: Hidden API createL2capSocket (authenticated/encrypted)
        try {
            val socket = createViaHiddenApi(device, psm, insecure = false)
            Log.i(TAG, "Socket created via hidden createL2capSocket + HiddenApiBypass")
            return socket to "hidden secure L2CAP"
        } catch (e: Throwable) {
            val msg = describe(e)
            Log.w(TAG, "createL2capSocket failed: $msg", e)
            failures += "createL2capSocket: $msg"
        }

        throw IOException("Failed to create BR/EDR L2CAP socket (${failures.joinToString("; ")})")
    }

    private fun tryPublicApi(device: BluetoothDevice, psm: Int): BluetoothSocket? {
        return try {
            val settingsClass = Class.forName("android.bluetooth.BluetoothSocketSettings")
            val builderClass = Class.forName("android.bluetooth.BluetoothSocketSettings\$Builder")

            val builder = builderClass.getDeclaredConstructor().newInstance()
            builderClass.getMethod("setSocketType", Int::class.javaPrimitiveType).invoke(builder, TYPE_L2CAP)
            builderClass.getMethod("setL2capPsm", Int::class.javaPrimitiveType).invoke(builder, psm)
            builderClass.getMethod("setAuthenticationRequired", Boolean::class.javaPrimitiveType).invoke(builder, false)
            builderClass.getMethod("setEncryptionRequired", Boolean::class.javaPrimitiveType).invoke(builder, false)
            val settings = builderClass.getMethod("build").invoke(builder)

            val createMethod = BluetoothDevice::class.java.getMethod("createUsingSocketSettings", settingsClass)
            createMethod.invoke(device, settings) as BluetoothSocket
        } catch (e: ClassNotFoundException) {
            null
        } catch (e: NoSuchMethodException) {
            null
        }
    }

    private fun createViaHiddenApi(device: BluetoothDevice, psm: Int, insecure: Boolean): BluetoothSocket {
        HiddenApiBypass.setExemptions("Landroid/bluetooth/")

        val methodName = if (insecure) "createInsecureL2capSocket" else "createL2capSocket"
        val method = BluetoothDevice::class.java.getDeclaredMethod(
            methodName,
            Int::class.javaPrimitiveType,
        )
        method.isAccessible = true
        return method.invoke(device, psm) as BluetoothSocket
    }

    private fun describe(e: Throwable): String {
        val cause = (e as? java.lang.reflect.InvocationTargetException)?.cause ?: e
        val name = cause::class.java.simpleName
        val message = cause.message?.take(60)
        return if (message.isNullOrBlank()) name else "$name: $message"
    }
}
