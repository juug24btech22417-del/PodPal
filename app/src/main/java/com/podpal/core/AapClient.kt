package com.podpal.core

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.util.Log
import com.podpal.core.l2cap.L2capSocketFactory
import java.io.IOException

/**
 * Battery over Apple's AAP protocol, the way CAPod does it when the BLE
 * advertisement is not usable.
 *
 * The pods expose AAP on a BR/EDR L2CAP socket at PSM 0x1001. After the
 * handshake and the "notification enable" messages the pods push battery
 * notifications with a real percentage (1% granularity, unlike the 10% nibbles
 * in the advertisement) plus an ear-detection notification.
 *
 * Layout of every frame (from CAPod's AapPacket / DefaultAapDeviceProfile):
 *
 *   0-1   packet type, little endian (0x0004 = message)
 *   2-3   service id
 *   4-5   command id, little endian (0x0004 battery, 0x0006 ear detection)
 *   6-    payload
 *
 * Battery payload: [count] then `count` entries of 5 bytes:
 *   [type: 0x01 single, 0x02 right, 0x04 left, 0x08 case]
 *   [+1 reserved] [+2 percent] [+3 charging state] [+4 reserved]
 *
 * Ear payload: [primary placement] [secondary placement],
 *   0x00 in ear, 0x01 not in ear, 0x02 in case, anything else disconnected.
 *
 * The socket is a plain public API: `BluetoothDevice.createInsecureL2capChannel`
 * (API 29+). The hidden `createInsecureL2capSocket` factory that older builds
 * used no longer exists on current ROMs, so it is only a last resort here.
 */
class AapClient(
    private val context: Context,
    private val onState: (PodState) -> Unit,
    private val onStemPress: ((pressType: Int, bud: Int) -> Unit)? = null,
    private val onDeviceInfo: ((PodDeviceInfo) -> Unit)? = null,
) {

    @Volatile
    private var running = false

    private val sleepLock = Object()

    private var worker: Thread? = null

    @Volatile
    private var socket: BluetoothSocket? = null

    /** Last readings, so a battery-only notification still reports ear state. */
    private var left: Battery? = null
    private var right: Battery? = null
    private var caseBattery: Battery? = null
    private var leftInEar = false
    private var rightInEar = false
    private var leftPlacement = Placement.OUTSIDE
    private var rightPlacement = Placement.OUTSIDE
    @Volatile
    private var primaryIsLeft = true
    private var rawPrimaryPlacement = Placement.OUTSIDE
    private var rawSecondaryPlacement = Placement.OUTSIDE
    private var ancMode = AncMode.OFF

    private var modelId = PodModels.ANY
    private var deviceName: String? = null
    private var deviceAddress = ""

    /** Which socket factory worked, for the diagnostics line. */
    private var socketRoute = ""

    private val socketFactory = L2capSocketFactory()

    /** Classic-link state of the pair; AAP only works while it is connected. */
    private val link = PodLink(context)

    private var handshakeAcked = false

    fun start() {
        if (running) return
        running = true
        worker = Thread({ loop() }, "podpal-aap").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        closeQuietly()
        synchronized(sleepLock) { sleepLock.notifyAll() }
        worker?.interrupt()
        worker = null
        link.stop()
        ScanStats.aapStatus = null
        ScanStats.linkStatus = null
    }

    /** Wakes the worker out of its retry/idle sleep when Bluetooth just connected. */
    fun kick() {
        if (!running) return
        if (socket == null) {
            synchronized(sleepLock) { sleepLock.notifyAll() }
        }
    }

    /** Forces an immediate reconnect to the newly selected multi-device profile. */
    fun switchDevice() {
        if (!running) return
        closeQuietly()
        synchronized(sleepLock) { sleepLock.notifyAll() }
    }

    private fun loop() {
        if (adapter() == null) {
            ScanStats.aapStatus = "AAP: no Bluetooth adapter"
            return
        }
        link.start()
        var lastConnectAsk = 0L
        val prefs = com.podpal.data.Prefs(context)
        while (running) {
            val device = link.bondedPods(prefs.activeDeviceAddress)
            if (device == null) {
                ScanStats.aapStatus = "AAP: no paired AirPods on this phone"
                ScanStats.linkStatus = "no paired AirPods"
                sleep(10_000)
                continue
            }
            deviceAddress = device.address
            deviceName = device.readableName()
            modelId = modelIdFor(deviceName)

            // The proxy is asynchronous; a false "disconnected" before it is up
            // would send us chasing a link that already exists.
            if (!link.profilesReady()) {
                sleep(1_000)
                continue
            }

            if (!link.isConnected(device)) {
                // This is the state the pods spend most of their life in: paired,
                // idle in the case, or connected to another host. They broadcast
                // only the short pairing frame then, and an L2CAP channel to them
                // opens and is dropped again, so connect is pointless — ask the
                // phone to bring the link up instead.
                ScanStats.linkStatus = "paired but not connected to this phone"
                // Clear previous-session readings so stale charging flags never leak into reconnect.
                left = null
                right = null
                caseBattery = null
                val now = System.currentTimeMillis()
                if (now - lastConnectAsk > CONNECT_ASK_INTERVAL_MS) {
                    lastConnectAsk = now
                    val asked = link.requestConnect(device)
                    ScanStats.aapStatus = if (asked) {
                        "AAP: pods paired but not connected — asked Android to connect them"
                    } else {
                        "AAP: pods paired but not connected — tap them in Bluetooth settings"
                    }
                }
                sleep(2_000)
                continue
            }

            ScanStats.linkStatus = "connected to this phone"
            var retryDelay = 3_000L
            try {
                connectAndRead(device)
            } catch (e: SecurityException) {
                ScanStats.aapStatus = "AAP: Bluetooth permission missing"
                retryDelay = 20_000
            } catch (e: Throwable) {
                ScanStats.aapStatus = "AAP: " + describe(e)
                Log.w(TAG, "AAP attempt failed", e)
                retryDelay = 5_000
            } finally {
                closeQuietly()
            }
            sleep(retryDelay)
        }
    }

    private fun adapter(): BluetoothAdapter? = try {
        context.getSystemService(BluetoothManager::class.java)?.adapter
    } catch (e: Exception) {
        null
    }

    @SuppressLint("MissingPermission")
    private fun connectAndRead(device: BluetoothDevice) {
        handshakeAcked = false
        ScanStats.aapStatus = "AAP: connecting to ${device.name}…"

        val (socket, route) = socketFactory.createSocket(device, AAP_PSM)
        this.socket = socket
        socketRoute = route
        connectWithTimeout(socket)
        ScanStats.aapStatus = "AAP: $socketRoute open, handshaking…"

        val out = socket.outputStream
        val handshakeHex = HANDSHAKE.joinToString(" ") { "%02X".format(it) }
        Log.i(TAG, "AAP SEND HANDSHAKE ($socketRoute): $handshakeHex")
        out.write(HANDSHAKE)
        out.flush()
        for (enable in NOTIFICATION_ENABLE) {
            val hex = enable.joinToString(" ") { "%02X".format(it) }
            Log.i(TAG, "AAP SEND ENABLE: $hex")
            out.write(enable)
            out.flush()
        }
        val initExtHex = INIT_EXT.joinToString(" ") { "%02X".format(it) }
        Log.i(TAG, "AAP SEND INIT_EXT: $initExtHex")
        out.write(INIT_EXT)
        out.flush()
        val keyReqHex = PRIVATE_KEY_REQUEST.joinToString(" ") { "%02X".format(it) }
        Log.i(TAG, "AAP SEND KEY_REQ: $keyReqHex")
        out.write(PRIVATE_KEY_REQUEST)
        out.flush()

        // 10s handshake watchdog: if neither ConnectResponse nor Message arrives within 10s,
        // close the socket so we don't hang in read() indefinitely on a half-open link.
        val watchdog = Thread({
            try {
                Thread.sleep(10_000)
                if (!handshakeAcked && running && this.socket === socket) {
                    Log.w(TAG, "AAP handshake watchdog expired after 10s, tearing down socket")
                    closeQuietly()
                }
            } catch (_: InterruptedException) {
            }
        }, "podpal-aap-watchdog").apply {
            isDaemon = true
            start()
        }

        val buffer = ByteArray(2048)
        val input = socket.inputStream
        ScanStats.aapStatus = "AAP: connected ($socketRoute), waiting for battery"
        try {
            while (running) {
                val length = input.read(buffer)
                if (length < 0) {
                    Log.w(TAG, "AAP read EOF: ret=$length (closed by remote)")
                    ScanStats.aapStatus = "AAP: session closed by the AirPods"
                    break
                }
                val frame = buffer.copyOfRange(0, length)
                val hex = frame.joinToString(" ") { "%02X".format(it) }
                Log.i(TAG, "AAP RECV [len=$length]: $hex")
                handleFrame(frame)
            }
        } catch (e: IOException) {
            Log.w(TAG, "AAP read failed: ${e.message}")
            ScanStats.aapStatus = "AAP: session closed (${e.message?.take(40) ?: "no data"})"
        } finally {
            watchdog.interrupt()
        }
    }

    /**
     * `connect()` has no timeout of its own and can block for a minute when the
     * peer stops answering, so it runs on its own thread and is abandoned (and
     * the socket closed) after a short deadline.
     */
    private fun connectWithTimeout(socket: BluetoothSocket) {
        var failure: Throwable? = null
        val thread = Thread(
            {
                try {
                    socket.connect()
                } catch (e: SecurityException) {
                    failure = IOException("Bluetooth connection permission was revoked", e)
                } catch (e: Throwable) {
                    failure = e
                }
            },
            "podpal-aap-connect",
        ).apply {
            isDaemon = true
            start()
        }
        thread.join(CONNECT_TIMEOUT_MS)
        if (thread.isAlive) {
            closeQuietly()
            thread.interrupt()
            throw IOException("connect timed out")
        }
        failure?.let { throw it }
    }

    private fun handleFrame(frame: ByteArray) {
        if (frame.size < 6) return
        val packetType = le16(frame, 0)
        if (packetType == PACKET_CONNECT_RESPONSE) {
            // 01 00 04 00 00 00 01 00 03 00 … — the handshake was accepted.
            val status = le16(frame, 4)
            if (!handshakeAcked) {
                handshakeAcked = true
                ScanStats.aapStatus = if (status == 0) {
                    "AAP: handshake accepted ($socketRoute), waiting for battery"
                } else {
                    "AAP: handshake refused (status 0x%04X)".format(status)
                }
                Log.i(TAG, ScanStats.aapStatus ?: "")
            }
            return
        }
        if (packetType != PACKET_MESSAGE) return
        if (!handshakeAcked) {
            handshakeAcked = true
            Log.i(TAG, "AAP first message received ($socketRoute)")
        }
        val command = le16(frame, 4)
        val payload = frame.copyOfRange(6, frame.size)

        when (command) {
            CMD_BATTERY -> handleBattery(payload)
            CMD_EAR_DETECTION -> handleEars(payload)
            CMD_BUD_ROLE -> handleBudRole(payload)
            CMD_SETTING -> handleSetting(payload)
            CMD_STEM_PRESS -> handleStemPress(payload)
            CMD_INFORMATION -> handleDeviceInfo(payload)
            else -> Unit
        }
    }

    private fun handleDeviceInfo(payload: ByteArray) {
        val info = DeviceInfoParser.parse(payload) ?: return
        Log.i(TAG, "AAP DEVICE_INFO: model=${info.modelNumber} fw=${info.firmwareVersion} sn=${info.serialNumber}")
        if (info.name.isNotBlank()) {
            deviceName = info.name
        }
        PodModels.byModelNumber(info.modelNumber)?.let { resolved ->
            modelId = resolved.id
        }
        onDeviceInfo?.invoke(info)
        emit()
    }

    private fun handleStemPress(payload: ByteArray) {
        if (payload.size < 2) return
        val pressType = payload[0].toInt() and 0xFF
        val bud = payload[1].toInt() and 0xFF
        Log.i(TAG, "AAP STEM_PRESS: type=0x%02X bud=0x%02X".format(pressType, bud))
        onStemPress?.invoke(pressType, bud)
    }

    /** Claims/unclaims raw stem press notifications (0x39). mask: 0x04=Triple, 0x08=Long, 0x00=Stock. */
    fun setStemConfig(claimedPressMask: Int) {
        val packet = byteArrayOf(
            0x04, 0x00, 0x04, 0x00,
            0x09, 0x00,
            SETTING_RAW_GESTURES, (claimedPressMask and 0x0F).toByte(),
            0x00, 0x00, 0x00,
        )
        sendPacket(packet)
    }

    private fun handleSetting(payload: ByteArray) {
        if (payload.size < 2) return
        val settingId = payload[0].toInt() and 0xFF
        val value = payload[1].toInt() and 0xFF
        if (settingId == SETTING_LISTEN_MODE) {
            ancMode = when (value) {
                0x01 -> AncMode.OFF
                0x02 -> AncMode.NOISE_CANCELLATION
                0x03 -> AncMode.TRANSPARENCY
                0x04 -> AncMode.ADAPTIVE
                else -> ancMode
            }
            Log.i(TAG, "AAP ANC Mode updated from device: $ancMode")
            emit()
        }
    }

    fun setAncMode(mode: AncMode) {
        this.ancMode = mode
        val wireValue = when (mode) {
            AncMode.OFF -> 0x01
            AncMode.NOISE_CANCELLATION -> 0x02
            AncMode.TRANSPARENCY -> 0x03
            AncMode.ADAPTIVE -> 0x04
        }
        val packet = byteArrayOf(
            0x04, 0x00, 0x04, 0x00,
            0x09, 0x00,
            SETTING_LISTEN_MODE.toByte(), wireValue.toByte(),
            0x00, 0x00, 0x00,
        )
        sendPacket(packet)
        emit()
    }

    private fun sendPacket(bytes: ByteArray) {
        Thread {
            try {
                socket?.outputStream?.let { out ->
                    out.write(bytes)
                    out.flush()
                    Log.i(TAG, "AAP SEND CMD: " + bytes.joinToString(" ") { "%02X".format(it) })
                }
            } catch (e: Exception) {
                Log.w(TAG, "AAP sendPacket failed: ${e.message}")
            }
        }.start()
    }

    private fun handleBattery(payload: ByteArray) {
        if (payload.isEmpty()) return
        val count = payload[0].toInt() and 0xFF
        if (count == 0) return

        var offset = 1
        var sawSomething = false
        for (i in 0 until count) {
            if (offset + 5 > payload.size) break
            val type = payload[offset].toInt() and 0xFF
            val percent = payload[offset + 2].toInt() and 0xFF
            val chargingState = payload[offset + 3].toInt() and 0xFF
            offset += 5
            // 127 is the fake reading the case sends after closing, 255 means
            // disconnected; neither is a real percentage.
            if (percent > 100) continue
            // AAP chargingState (verified against LibrePods / Apple AAP spec):
            //   0x00 = unknown/normal
            //   0x01 = actively charging
            //   0x02 = discharging (not charging)
            //   0x04 = disconnected (slot empty / case out of range)
            if (chargingState == 0x04) continue
            val isCharging = chargingState == 0x01
            val charging = when (type) {
                BATTERY_LEFT -> isCharging && leftPlacement != Placement.IN_EAR
                BATTERY_RIGHT -> isCharging && rightPlacement != Placement.IN_EAR
                else -> isCharging
            }
            val battery = Battery(percent, charging)
            when (type) {
                BATTERY_LEFT -> left = battery
                BATTERY_RIGHT -> right = battery
                BATTERY_CASE -> caseBattery = battery
                BATTERY_SINGLE -> {
                    // Single/headset devices (Max, Beats) report one level.
                    left = battery
                    right = battery
                }

                else -> continue
            }
            sawSomething = true
        }
        if (sawSomething) emit()
    }

    private fun handleBudRole(payload: ByteArray) {
        if (payload.size < 4) return
        if ((payload[1].toInt() and 0xFF) != 0x00) return
        val podId = payload[0].toInt() and 0xFF
        val isLeft = when (podId) {
            0x01 -> true
            0x02 -> false
            else -> return
        }
        if (primaryIsLeft != isLeft) {
            primaryIsLeft = isLeft
            applyMappedPlacements()
            emit()
        }
    }

    fun updatePrimaryIsLeft(isLeft: Boolean) {
        if (primaryIsLeft != isLeft) {
            primaryIsLeft = isLeft
            applyMappedPlacements()
        }
    }

    private fun handleEars(payload: ByteArray) {
        if (payload.size < 2) return
        val primary = payload[0].toInt() and 0xFF
        val secondary = payload[1].toInt() and 0xFF
        rawPrimaryPlacement = decodePlacement(primary)
        rawSecondaryPlacement = decodePlacement(secondary)
        applyMappedPlacements()
        emit()
    }

    private fun applyMappedPlacements() {
        leftPlacement = if (primaryIsLeft) rawPrimaryPlacement else rawSecondaryPlacement
        rightPlacement = if (primaryIsLeft) rawSecondaryPlacement else rawPrimaryPlacement
        leftInEar = leftPlacement == Placement.IN_EAR
        rightInEar = rightPlacement == Placement.IN_EAR
        if (leftInEar) left = left?.copy(charging = false)
        if (rightInEar) right = right?.copy(charging = false)
    }

    private fun decodePlacement(wireValue: Int): Placement = when (wireValue) {
        0x00 -> Placement.IN_EAR
        0x02 -> Placement.IN_CASE
        else -> Placement.OUTSIDE
    }

    private fun emit() {
        val l = left ?: Battery.UNKNOWN
        val r = right ?: Battery.UNKNOWN
        val c = caseBattery ?: Battery.UNKNOWN
        val lid = if (leftPlacement == Placement.IN_CASE || rightPlacement == Placement.IN_CASE) {
            true // Buds active inside the case, lid is open
        } else if (c.charging) {
            null
        } else {
            false // Buds outside case, case closed
        }
        ScanStats.aapStatus = "AAP: connected, ${l.text()} / ${r.text()} / ${c.text()}"
        onState(
            PodState(
                modelId = modelId,
                modelName = deviceName?.takeIf { it.isNotBlank() } ?: PodModels.nameOf(modelId),
                left = l,
                right = r,
                caseBattery = c,
                primaryIsLeft = primaryIsLeft,
                leftInEar = leftInEar,
                rightInEar = rightInEar,
                lidOpen = lid,
                address = deviceAddress,
                rssi = 0,
                updatedAt = System.currentTimeMillis(),
                leftPlacement = leftPlacement,
                rightPlacement = rightPlacement,
                ancMode = ancMode,
            ),
        )
    }

    private fun closeQuietly() {
        val current = socket ?: return
        socket = null
        try {
            current.close()
        } catch (e: Exception) {
            // Already gone.
        }
    }

    private fun describe(e: Throwable): String {
        val cause = (e as? java.lang.reflect.InvocationTargetException)?.cause ?: e
        val name = cause::class.java.simpleName
        val message = cause.message?.take(60)
        return if (message.isNullOrBlank()) name else "$name: $message"
    }

    private fun sleep(millis: Long) {
        if (!running) return
        synchronized(sleepLock) {
            if (!running) return
            try {
                sleepLock.wait(millis)
            } catch (e: InterruptedException) {
                if (!running) Thread.currentThread().interrupt()
            }
        }
    }

    private fun le16(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)

    private fun modelIdFor(name: String?): Int =
        PodModels.inferFromName(name)?.id ?: PodModels.ANY

    companion object {
        const val TAG = "PodPalAap"

        /** AAP lives on this BR/EDR L2CAP PSM (CAPod's AapConnection.PSM). */
        const val AAP_PSM = 0x1001

        /** How long a socket connect may take before it is abandoned. */
        const val CONNECT_TIMEOUT_MS = 5_000L

        /** How often to ask Android to bring the classic link up. */
        const val CONNECT_ASK_INTERVAL_MS = 15_000L

        const val PACKET_CONNECT_RESPONSE = 0x0001
        const val PACKET_MESSAGE = 0x0004

        /** 04 00 04 00 30 00 05 00 — request the IRK/ENC keys. */
        val PRIVATE_KEY_REQUEST = byteArrayOf(
            0x04, 0x00, 0x04, 0x00, 0x30, 0x00, 0x05, 0x00,
        )

        val HANDSHAKE = byteArrayOf(
            0x00, 0x00, 0x04, 0x00, 0x01, 0x00, 0x02, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        )

        /** Tells the pods to push battery/ear/settings notifications. */
        val NOTIFICATION_ENABLE = listOf(
            byteArrayOf(
                0x04, 0x00, 0x04, 0x00, 0x0F, 0x00,
                0xFF.toByte(), 0xFF.toByte(), 0xEF.toByte(), 0xFF.toByte(),
            ),
            byteArrayOf(
                0x04, 0x00, 0x04, 0x00, 0x0F, 0x00,
                0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
            ),
        )

        /** Enables extended features on newer models; older ones ignore it. */
        val INIT_EXT = byteArrayOf(
            0x04, 0x00, 0x04, 0x00, 0x4D, 0x00, 0xD7.toByte(), 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        )

        const val CMD_BATTERY = 0x0004
        const val CMD_EAR_DETECTION = 0x0006
        const val CMD_BUD_ROLE = 0x0008
        const val CMD_SETTING = 0x0009
        const val CMD_STEM_PRESS = 0x0019
        const val CMD_INFORMATION = 0x001D
        const val SETTING_LISTEN_MODE = 0x0D
        const val SETTING_RAW_GESTURES: Byte = 0x39

        const val STEM_SINGLE = 0x05
        const val STEM_DOUBLE = 0x06
        const val STEM_TRIPLE = 0x07
        const val STEM_LONG = 0x08

        const val BATTERY_SINGLE = 0x01
        const val BATTERY_RIGHT = 0x02
        const val BATTERY_LEFT = 0x04
        const val BATTERY_CASE = 0x08
    }
}
