package com.podpal.core

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.util.Log

/**
 * The classic (BR/EDR) side of the pods: what they are bonded to, and whether
 * they are actually connected right now.
 *
 * This matters more than it looks. Apple's pods only broadcast the full
 * `07 19 01 …` status frame, and only answer on AAP's L2CAP channel, while they
 * are connected to this phone over classic Bluetooth. Disconnected (in the
 * case, or connected to another host) they broadcast the short pairing frame
 * `07 0F 00 …` instead, and an L2CAP channel to them opens and is closed again
 * immediately — which is exactly the `read ret: -1` failure.
 *
 * CAPod gates its whole AAP session on this same fact: it connects only to
 * devices in the HEADSET profile's `connectedDevices` list.
 */
class PodLink(context: Context) {

    private val appContext = context.applicationContext

    private val adapter: BluetoothAdapter? = try {
        appContext.getSystemService(BluetoothManager::class.java)?.adapter
    } catch (e: Exception) {
        null
    }

    @Volatile
    private var headset: BluetoothProfile? = null

    @Volatile
    private var a2dp: BluetoothProfile? = null

    /** LE Audio only exists from Android 13; 22 is BluetoothProfile.LE_AUDIO. */
    @Volatile
    private var leAudio: BluetoothProfile? = null

    private var listening = false

    private val listener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            when (profile) {
                BluetoothProfile.HEADSET -> headset = proxy
                BluetoothProfile.A2DP -> a2dp = proxy
                LE_AUDIO -> leAudio = proxy
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            when (profile) {
                BluetoothProfile.HEADSET -> headset = null
                BluetoothProfile.A2DP -> a2dp = null
                LE_AUDIO -> leAudio = null
            }
        }
    }

    /** Profile proxies connect asynchronously, so this is best-effort by nature. */
    @SuppressLint("MissingPermission")
    fun start() {
        val radio = adapter ?: return
        if (listening) return
        listening = true
        try {
            radio.getProfileProxy(appContext, listener, BluetoothProfile.HEADSET)
            radio.getProfileProxy(appContext, listener, BluetoothProfile.A2DP)
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                radio.getProfileProxy(appContext, listener, LE_AUDIO)
            }
        } catch (e: Exception) {
            Log.w(TAG, "could not get profile proxies", e)
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        val radio = adapter ?: return
        if (!listening) return
        listening = false
        try {
            headset?.let { radio.closeProfileProxy(BluetoothProfile.HEADSET, it) }
            a2dp?.let { radio.closeProfileProxy(BluetoothProfile.A2DP, it) }
            leAudio?.let { radio.closeProfileProxy(LE_AUDIO, it) }
        } catch (e: Exception) {
            Log.w(TAG, "could not release profile proxies", e)
        }
        headset = null
        a2dp = null
        leAudio = null
    }

    /**
     * All bonded AirPods / Beats pairs on this phone, for multi-device switching.
     */
    @SuppressLint("MissingPermission")
    fun allBondedPods(): List<BluetoothDevice> = try {
        adapter?.bondedDevices?.filter { device ->
            val name = device.name ?: ""
            name.contains("AirPods", ignoreCase = true) ||
                name.contains("Beats", ignoreCase = true)
        }?.sortedBy { it.name ?: "" } ?: emptyList()
    } catch (e: Exception) {
        Log.w(TAG, "could not read bonded devices", e)
        emptyList()
    }

    /**
     * The bonded pair, which is the only stable handle: the pods rotate their
     * BLE address, and AAP needs the bonded device anyway.
     */
    @SuppressLint("MissingPermission")
    fun bondedPods(preferredAddress: String? = null): BluetoothDevice? {
        val list = allBondedPods()
        if (list.isEmpty()) return null
        if (!preferredAddress.isNullOrBlank()) {
            list.firstOrNull { it.address == preferredAddress }?.let { return it }
        }
        return list.firstOrNull { isConnected(it) } ?: list.firstOrNull()
    }

    /**
     * Stable address for the pair seen over BLE. Prefers AirPods/Beats names,
     * then falls back to any bonded device so a renamed pair still gets its
     * location saved.
     */
    @SuppressLint("MissingPermission")
    fun bondedAddress(preferredAddress: String? = null): String? {
        val pods = allBondedPods()
        if (pods.isNotEmpty()) {
            if (!preferredAddress.isNullOrBlank()) {
                pods.firstOrNull { it.address == preferredAddress }?.let { return it.address }
            }
            (pods.firstOrNull { isConnected(it) } ?: pods.firstOrNull())?.let { return it.address }
        }
        val bonded = try {
            adapter?.bondedDevices
        } catch (e: Exception) {
            null
        } ?: return null
        if (!preferredAddress.isNullOrBlank()) {
            bonded.firstOrNull { it.address == preferredAddress }?.let { return it.address }
        }
        return bonded.firstOrNull { isConnected(it) }?.address
    }

    /** True only while the phone holds a classic link to this device. */
    @SuppressLint("MissingPermission")
    fun isConnected(device: BluetoothDevice): Boolean {
        for (proxy in listOf(headset, a2dp, leAudio)) {
            val connected = try {
                proxy?.connectedDevices
            } catch (e: Exception) {
                null
            }
            if (connected?.any { it.address == device.address } == true) return true
        }
        return false
    }

    /**
     * Forgets the Bluetooth bond, like the system's "Forget device". This uses
     * a hidden API, so it is best effort and reports whether Android accepted it.
     */
    @SuppressLint("MissingPermission")
    fun forget(device: BluetoothDevice): Boolean {
        try {
            com.podpal.core.l2cap.HiddenApiBypass.setExemptions("Landroid/bluetooth/")
        } catch (_: Exception) {
        }
        return try {
            val method = BluetoothDevice::class.java.getMethod("removeBond")
            method.invoke(device) as? Boolean ?: false
        } catch (e: Exception) {
            Log.w(TAG, "could not remove bond", e)
            false
        }
    }

    /** True once the profile proxies are up, so a "false" really means disconnected. */
    fun profilesReady(): Boolean = headset != null || a2dp != null

    /**
     * Asks Android to bring the classic link up, the same call the system's own
     * "tap to connect" makes. Hidden from the public SDK, so it is attempted
     * through reflection and simply reports failure if the ROM refuses.
     */
    @SuppressLint("MissingPermission")
    fun requestConnect(device: BluetoothDevice): Boolean {
        try {
            com.podpal.core.l2cap.HiddenApiBypass.setExemptions("Landroid/bluetooth/")
        } catch (_: Exception) {
        }
        var asked = false
        val candidates = listOf(
            a2dp to "android.bluetooth.BluetoothA2dp",
            headset to "android.bluetooth.BluetoothHeadset",
        )
        for ((proxy, className) in candidates) {
            val target = proxy ?: continue
            try {
                val method = Class.forName(className)
                    .getMethod("connect", BluetoothDevice::class.java)
                val result = method.invoke(target, device)
                if (result is Boolean) asked = asked || result
                else asked = true
            } catch (e: Exception) {
                Log.d(TAG, "connect via $className refused: ${e.javaClass.simpleName}")
            }
        }
        return asked
    }

    private companion object {
        const val TAG = "PodPalLink"

        /** BluetoothProfile.LE_AUDIO, which is not in the API 29 SDK. */
        const val LE_AUDIO = 22
    }
}

/** Pairing permission can be withdrawn between enumerating a device and reading its name. */
internal fun BluetoothDevice.readableName(): String? = try {
    name?.takeIf { it.isNotBlank() }
} catch (_: SecurityException) {
    null
}
