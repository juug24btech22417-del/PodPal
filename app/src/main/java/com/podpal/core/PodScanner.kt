package com.podpal.core

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Wraps BluetoothLeScanner and emits parsed AirPods state.
 *
 * AirPods rotate their BLE address, so devices are not tracked by address;
 * every advertisement that decodes correctly is reported and the caller
 * decides which pair it belongs to.
 *
 * Scanning is deliberately stubborn, and it cycles through settings
 * combinations until a real AirPods status record (Apple type 0x07) arrives.
 *
 * The configuration matrix mirrors what CAPod offers its users, because the
 * reasons it gives for those options are exactly the wall this app keeps
 * hitting:
 *
 *  * Some Samsung/One UI controllers drop or badly de-duplicate legacy
 *    advertisers in a fully open scan, and only behave when the controller is
 *    given a manufacturer-data filter to program into firmware. So one variant
 *    asks for company 0x004C only, another for 0x004C with a 0x07 first byte.
 *  * Some OEM stacks deliver scan callbacks so unreliably that only a
 *    broadcast-based (PendingIntent) scan works. That is a different delivery
 *    path inside the Bluetooth process, not a different filter, so it is worth
 *    trying on its own.
 *  * Anything the controller batches is held until flushed, so results are
 *    flushed every half second.
 */
class PodScanner(
    private val context: Context,
    private val modelFilter: () -> Int,
    private val onState: (PodState) -> Unit,
    private val initialVariant: () -> Int = { 0 },
    private val onVariantLocked: (Int) -> Unit = {},
) {

    private val handler = Handler(Looper.getMainLooper())

    /**
     * Scan callbacks are delivered on this thread, not the main thread.
     *
     * A busy room produces thousands of advertisements a second (the failing
     * report showed 4,363 non-Apple packets against 609 Apple ones). Delivering
     * all of those to the main looper, which is also redrawing the battery rows
     * once a second, builds a backlog the stack then starts dropping — and the
     * packet that gets dropped is the AirPods one, because it is rare.
     */
    private var scanThread: HandlerThread? = null

    private var scanHandler: Handler? = null

    /** The caller wants scanning; retries keep going while this is true. */
    @Volatile
    private var wanted = false

    /** A startScan() call is currently registered with the framework. */
    @Volatile
    private var registered = false

    @Volatile
    private var variantIndex = 0

    /** A variant has produced a 0x07 packet, so stop cycling. */
    @Volatile
    private var locked = false

    @Volatile
    private var lastResultAt = 0L

    @Volatile
    private var lastProximityAt = 0L

    /**
     * Last packet that decoded to real pod state.
     *
     * This, not [lastProximityAt], decides whether a scan configuration is
     * good. A configuration that only ever delivers the pairing-mode frame is
     * useless even though it produces plenty of 0x07 packets, and locking onto
     * it stopped the rotation dead.
     */
    @Volatile
    private var lastDecodedAt = 0L

    /** When the current scan configuration was started. */
    @Volatile
    private var scanStartedAt = 0L

    /** Counter snapshots taken when the live configuration was started. */
    private var cfgPackets = 0
    private var cfgProximity = 0
    private var cfgDecoded = 0

    /** The scanner the live scan was started on, so it can be stopped. */
    @Volatile
    private var activeScanner: BluetoothLeScanner? = null

    /** Whether the live scan delivers through [scanIntent] instead of [callback]. */
    @Volatile
    private var activeIndirect = false

    private var scanIntent: PendingIntent? = null

    private var relay: BroadcastReceiver? = null

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            handle(result)
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { handle(it) }
        }

        override fun onScanFailed(errorCode: Int) {
            handleScanFailed(errorCode)
        }
    }

    fun start() {
        if (wanted) return
        wanted = true
        variantIndex = initialVariant().coerceIn(0, VARIANTS.lastIndex)
        locked = false
        ScanStats.reset()
        if (scanThread == null) {
            val thread = HandlerThread("podpal-scan")
            thread.start()
            scanThread = thread
            scanHandler = Handler(thread.looper)
        }
        registerRelay()
        scanHandler?.post(flusher)
        attemptStart()
    }

    fun stop() {
        wanted = false
        handler.removeCallbacksAndMessages(null)
        stopScan()
        unregisterRelay()
        scanHandler?.removeCallbacksAndMessages(null)
        scanThread?.quitSafely()
        scanThread = null
        scanHandler = null
        ScanStats.running = false
        ScanStats.error = null
    }

    /**
     * All Apple manufacturer-data payloads in this advertisement.
     *
     * AirPods put two Apple records in one broadcast (Find My 0x12 and status
     * 0x07) as separate AD structures. ScanRecord.getManufacturerSpecificData()
     * keeps only one of them, so walk the raw AD structures and take every
     * company-0x004C payload.
     */
    private fun appleDataBlobs(result: ScanResult): List<ByteArray> {
        val out = ArrayList<ByteArray>(2)
        val raw = try {
            result.scanRecord?.bytes
        } catch (e: Exception) {
            null
        }
        if (raw != null) {
            var at = 0
            while (at < raw.size) {
                val len = raw[at].toInt() and 0xFF
                if (len == 0) break
                val end = at + 1 + len
                if (end > raw.size) break
                val type = raw[at + 1].toInt() and 0xFF
                if (type == 0xFF && len >= 3) {
                    val company = (raw[at + 2].toInt() and 0xFF) or
                        ((raw[at + 3].toInt() and 0xFF) shl 8)
                    if (company == AirPodsAdv.APPLE_COMPANY_ID) {
                        out += raw.copyOfRange(at + 4, end)
                    }
                }
                at = end
            }
        }
        if (out.isEmpty()) {
            try {
                result.scanRecord?.getManufacturerSpecificData(AirPodsAdv.APPLE_COMPANY_ID)?.let { out += it }
            } catch (_: Exception) {
            }
        }
        return out
    }

    private fun handle(result: ScanResult) {
        val now = System.currentTimeMillis()
        lastResultAt = now
        ScanStats.total.incrementAndGet()

        val blobs = appleDataBlobs(result)
        val messages = blobs.flatMap { AirPodsAdv.messages(it) }

        var firstType: Int? = null
        var status: ByteArray? = null
        for (message in messages) {
            if (message.isEmpty()) continue
            val type = message[0].toInt() and 0xFF
            if (firstType == null) firstType = type
            if (type == AirPodsAdv.TYPE_PROXIMITY && status == null) status = message
        }

        val modelName = status?.let { message ->
            AirPodsAdv.parse(message, result.device.address, result.rssi, now)?.modelName
        }
        // Only the name carried in the advertisement itself. Asking the device
        // for its name is a blocking round trip to the remote device, and doing
        // that for every packet is what starved this callback.
        NearbyLog.record(
            NearbyDevice(
                address = result.device.address,
                name = result.scanRecord?.deviceName,
                rssi = result.rssi,
                appleType = firstType,
                model = modelName,
                lastSeen = now,
            ),
        )

        if (messages.isEmpty() || firstType == null) return

        val hexBlob = blobs.firstOrNull { blob ->
            AirPodsAdv.messages(blob).any { it.isNotEmpty() && (it[0].toInt() and 0xFF) == AirPodsAdv.TYPE_PROXIMITY }
        } ?: blobs.first()
        val hex = hexBlob.joinToString(" ") { "%02X".format(it) }
        ScanStats.apple.incrementAndGet()
        for (message in messages) if (message.isNotEmpty()) ScanStats.countType(message[0].toInt() and 0xFF)
        ScanStats.lastAppleHex = hex
        ScanStats.recordRaw(firstType, result.rssi, hex)

        val proximity = status ?: return
        lastProximityAt = now
        ScanStats.proximity.incrementAndGet()
        ScanStats.lastProximityAt = now
        ScanStats.lastProximityHex = hex

        // Decoded off the scan thread, handed to the main thread: the service
        // shows a popup and touches notifications.
        when (val decoded = AirPodsAdv.decode(proximity, result.device.address, result.rssi, now)) {
            is AdvResult.Rejected -> ScanStats.lastReject = decoded.reason

            is AdvResult.PairingMode -> {
                ScanStats.pairingMode.incrementAndGet()
                ScanStats.lastPairingModel = decoded.modelName
                ScanStats.lastReject = "pairing-mode frame, no battery in it"
            }

            is AdvResult.Decoded -> {
                // Only a real status frame proves the configuration is right.
                lastDecodedAt = now
                if (!locked) {
                    locked = true
                    onVariantLocked(variantIndex)
                }
                val want = modelFilter()
                if (want != PodModels.ANY && want != decoded.state.modelId) {
                    ScanStats.lastReject = "other model ${decoded.state.modelName}"
                    return
                }
                ScanStats.decoded.incrementAndGet()
                ScanStats.lastReject = null
                val state = decoded.state
                Log.i(TAG, "DECODED (${VARIANTS[variantIndex].label}): L=${state.left} R=${state.right} C=${state.caseBattery} lid=${state.lidOpen} hex=$hex")
                handler.post { onState(state) }
            }
        }
    }

    private fun handleScanFailed(errorCode: Int) {
        Log.w(TAG, "scan failed: $errorCode")
        // Tear the old registration down properly: leaving a stale handle behind
        // makes the next startScan() fail with "already started" and loop.
        stopScan()
        ScanStats.running = false
        ScanStats.error = "scan failed, code $errorCode"
        if (wanted) handler.postDelayed({ if (wanted) nextVariant() }, RETRY_MS)
    }

    /** A configuration this phone rejects: stop retrying it and try the next one. */
    private fun failVariant(reason: String) {
        stopScan()
        ScanStats.running = false
        ScanStats.error = reason
        Log.w(TAG, reason)
        if (!wanted) return
        handler.removeCallbacks(watchdog)
        handler.postDelayed({ if (wanted) nextVariant() }, RETRY_MS)
    }

    @SuppressLint("MissingPermission")
    private fun attemptStart() {
        if (!wanted) return

        val adapter = try {
            context.getSystemService(BluetoothManager::class.java)?.adapter
        } catch (e: Exception) {
            null
        }
        if (adapter == null) {
            fail("this phone reports no Bluetooth adapter")
            return
        }
        if (!adapter.isEnabled) {
            fail("Bluetooth is switched off")
            return
        }

        val scanner: BluetoothLeScanner? = try {
            adapter.bluetoothLeScanner
        } catch (e: SecurityException) {
            fail("Nearby devices permission is not granted")
            return
        }
        if (scanner == null) {
            fail("Bluetooth scanner is unavailable")
            return
        }

        val variant = VARIANTS[variantIndex]
        val scanHandler = scanHandler
        if (scanHandler == null) {
            fail("scan thread is not running")
            return
        }

        // The framework calls are made from the scan thread on purpose: the
        // platform binds the scan callback to the looper of the thread that
        // starts the scan, so this keeps a few thousand advertisements per
        // second off the UI thread.
        scanHandler.post { startScanOn(scanner, variant) }
    }

    @SuppressLint("MissingPermission")
    private fun startScanOn(scanner: BluetoothLeScanner, variant: ScanVariant) {
        if (!wanted) return
        stopScan()

        val filters = when (variant.filter) {
            FilterKind.OPEN -> null
            FilterKind.APPLE_COMPANY -> listOf(appleFilter())
            FilterKind.AIRPODS_TYPE -> listOf(airPodsFilter())
            FilterKind.PROXIMITY_STATUS -> listOf(proximityFilter())
        }

        try {
            if (variant.indirect) {
                val intent = scanIntent()
                if (intent == null) {
                    fail("could not set up the broadcast callback")
                    return
                }
                scanner.startScan(filters, settingsFor(variant), intent)
            } else {
                scanner.startScan(filters, settingsFor(variant), callback)
            }
            activeScanner = scanner
            activeIndirect = variant.indirect
            registered = true
            val now = System.currentTimeMillis()
            lastResultAt = now
            scanStartedAt = now
            ScanStats.config = variant.label
            cfgPackets = ScanStats.total.get()
            cfgProximity = ScanStats.proximity.get()
            cfgDecoded = ScanStats.decoded.get()
            if (lastProximityAt == 0L) lastProximityAt = now
            ScanStats.running = true
            ScanStats.error = null
            handler.removeCallbacks(watchdog)
            handler.postDelayed(watchdog, WATCHDOG_MS)
            Log.i(TAG, "scanning with ${variant.label}")
        } catch (e: SecurityException) {
            fail("Nearby devices permission is not granted")
        } catch (e: IllegalStateException) {
            failVariant("Bluetooth scanner rejected this configuration")
        } catch (e: Exception) {
            failVariant(e.message ?: "scan could not start")
        }
    }

    /** Company id 0x004C and nothing else, matched in the controller. */
    private fun appleFilter(): ScanFilter = ScanFilter.Builder()
        .setManufacturerData(AirPodsAdv.APPLE_COMPANY_ID, null, null)
        .build()

    /** A looser filter: anything whose Apple payload starts with the 0x07 type. */
    private fun airPodsFilter(): ScanFilter = ScanFilter.Builder()
        .setManufacturerData(
            AirPodsAdv.APPLE_COMPANY_ID,
            byteArrayOf(AirPodsAdv.TYPE_PROXIMITY.toByte()),
            byteArrayOf(0xFF.toByte()),
        )
        .build()

    /**
     * CAPod's own filter: company 0x004C plus the bytes `07 19`, i.e. "type 0x07,
     * length 0x19". Built as a 27-byte pattern with a mask over the first two
     * bytes, exactly like CAPod's ProximityPairing.getBleScanFilter().
     *
     * This is a controller-level (offloaded) filter, and that is the whole
     * trick: this phone hands an unfiltered scan the 17-byte `07 0F 00 …`
     * variant of the AirPods advertisement, while the 27-byte status frame is
     * only delivered when the controller is asked to match on `07 19`. Same
     * that makes CAPod work on this device and made PodPal look blind.
     */
    private fun proximityFilter(): ScanFilter {
        val data = ByteArray(STATUS_RECORD_LENGTH).apply {
            this[0] = AirPodsAdv.TYPE_PROXIMITY.toByte()
            this[1] = STATUS_RECORD_BODY_LENGTH.toByte()
        }
        val mask = ByteArray(STATUS_RECORD_LENGTH).apply {
            this[0] = 0xFF.toByte()
            this[1] = 0xFF.toByte()
        }
        return ScanFilter.Builder()
            .setManufacturerData(AirPodsAdv.APPLE_COMPANY_ID, data, mask)
            .build()
    }

    private fun settingsFor(variant: ScanVariant): ScanSettings {
        val builder = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            // Batching is off for most variants so the one packet that matters
            // arrives at once. The batched variants turn it on on purpose:
            // Samsung's stack holds back some Apple status advertisements unless
            // the controller is allowed to keep them in a batch (LibrePods uses
            // 500 ms with the 07 19 filter for exactly this reason).
            .setReportDelay(variant.reportDelayMs)
        if (variant.maxReports) {
            // The duplicate filter is what makes the controller report an
            // advertiser once and then stay quiet. Asking for every
            // advertisement turns it off. This is what CAPod's LOW_LATENCY
            // scanner has always done.
            builder
                .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
                .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
        }
        if (variant.legacyOnly) {
            try {
                builder.setLegacy(true)
            } catch (e: Exception) {
                Log.w(TAG, "legacy scan settings rejected", e)
            }
        }
        return builder.build()
    }

    private fun registerRelay() {
        if (relay != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                if (intent?.action != ACTION_SCAN_RESULTS) return
                val error = intent.getIntExtra(BluetoothLeScanner.EXTRA_ERROR_CODE, -1)
                val results = intent.getParcelableArrayExtra(RESULTS_EXTRA)
                    ?.filterIsInstance<ScanResult>()
                    ?: emptyList()
                if (results.isEmpty() && error != -1) {
                    handleScanFailed(error)
                    return
                }
                results.forEach { handle(it) }
            }
        }
        try {
            ContextCompat.registerReceiver(
                context,
                receiver,
                IntentFilter(ACTION_SCAN_RESULTS),
                ContextCompat.RECEIVER_EXPORTED,
            )
            relay = receiver
        } catch (e: Exception) {
            Log.w(TAG, "could not register the scan relay", e)
        }
    }

    private fun unregisterRelay() {
        val receiver = relay ?: return
        relay = null
        try {
            context.unregisterReceiver(receiver)
        } catch (e: Exception) {
            Log.w(TAG, "could not unregister the scan relay", e)
        }
    }

    private fun scanIntent(): PendingIntent? = try {
        scanIntent ?: PendingIntent.getBroadcast(
            context,
            0,
            Intent(ACTION_SCAN_RESULTS).setPackage(context.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        ).also { scanIntent = it }
    } catch (e: Exception) {
        Log.w(TAG, "could not create the scan PendingIntent", e)
        null
    }

    /**
     * Pulls anything the controller is holding. With reportDelay at zero this
     * should be a no-op, but some stacks batch anyway and then sit on the
     * results until a flush arrives.
     */
    private val flusher = object : Runnable {
        override fun run() {
            val threadHandler = scanHandler
            val scanner = activeScanner
            if (wanted && registered && !activeIndirect && scanner != null) {
                try {
                    scanner.flushPendingScanResults(callback)
                } catch (e: SecurityException) {
                    ScanStats.error = "Nearby devices permission is not granted"
                } catch (e: Exception) {
                    // Nothing to do: a controller without support just ignores it.
                }
            }
            if (wanted) threadHandler?.postDelayed(this, FLUSH_MS)
        }
    }

    private fun fail(reason: String) {
        registered = false
        ScanStats.running = false
        ScanStats.error = reason
        Log.w(TAG, reason)
        if (!wanted) return
        handler.removeCallbacks(watchdog)
        handler.postDelayed({ attemptStart() }, RETRY_MS)
    }

    /** Tries the next settings combination; called when a config looks wrong. */
    private fun nextVariant() {
        val pkts = ScanStats.total.get() - cfgPackets
        val prox = ScanStats.proximity.get() - cfgProximity
        val dec = ScanStats.decoded.get() - cfgDecoded
        Log.i(
            TAG,
            "leaving '${VARIANTS[variantIndex].label}': pkts=$pkts apple=${ScanStats.apple.get()} prox=$prox dec=$dec reject=${ScanStats.lastReject} lastApple=${ScanStats.lastAppleHex}",
        )
        // Record what the configuration being abandoned actually achieved.
        ScanStats.closeConfig(
            label = VARIANTS[variantIndex].label,
            packets = pkts,
            proximity = prox,
            decoded = dec,
            error = ScanStats.error,
        )
        variantIndex = (variantIndex + 1) % VARIANTS.size
        locked = false
        val now = System.currentTimeMillis()
        lastProximityAt = now
        lastDecodedAt = now
        attemptStart()
    }

    /** Restarts a scan the system quietly stopped, and rotates settings until a packet decodes. */
    private val watchdog = object : Runnable {
        override fun run() {
            if (!wanted) return
            val now = System.currentTimeMillis()
            val silent = now - lastResultAt
            val undecoded = now - lastDecodedAt

            when {
                silent > RESTART_AFTER_MS -> {
                    Log.w(TAG, "no BLE packets for ${silent}ms, restarting scan")
                    nextVariant()
                }

                // Anything undecoded for a full turn means this configuration
                // cannot produce battery, however many 0x07 packets it yields.
                !locked && now - scanStartedAt > ROTATE_MS -> {
                    Log.i(TAG, "nothing decoded yet, trying the next scan configuration")
                    nextVariant()
                }

                locked && undecoded > UNLOCK_MS -> {
                    Log.i(TAG, "AirPods status stopped decoding, cycling configurations again")
                    nextVariant()
                }

                else -> handler.postDelayed(this, WATCHDOG_MS)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        if (!registered) return
        val scanner = activeScanner
        val indirect = activeIndirect
        activeScanner = null
        activeIndirect = false
        registered = false
        if (scanner == null) return
        try {
            if (indirect) {
                scanIntent()?.let { scanner.stopScan(it) }
            } else {
                scanner.stopScan(callback)
            }
        } catch (e: Exception) {
            Log.w(TAG, "stopScan failed", e)
        }
    }

    private enum class FilterKind { OPEN, APPLE_COMPANY, AIRPODS_TYPE, PROXIMITY_STATUS }

    private data class ScanVariant(
        val label: String,
        val filter: FilterKind = FilterKind.OPEN,
        val legacyOnly: Boolean = false,
        val indirect: Boolean = false,
        val maxReports: Boolean = false,
        val reportDelayMs: Long = 0L,
    )

    private companion object {
        const val TAG = "PodScanner"
        const val ACTION_SCAN_RESULTS = "com.podpal.action.SCAN_RESULTS"
        const val WATCHDOG_MS = 10_000L
        const val RESTART_AFTER_MS = 45_000L
        const val FLUSH_MS = 500L

        /**
         * The key the Bluetooth process puts the results under.
         *
         * [BluetoothLeScanner.EXTRA_RESULTS] is not in the public SDK, so the
         * literal is used; its value has not changed since the API was added.
         */
        const val RESULTS_EXTRA = "results"

        /**
         * How long without a 0x07 packet before trying the next configuration.
         * Long enough that a configuration gets a real chance: every switch
         * stops and restarts the scan, and the controller needs a couple of
         * seconds after each start before it reports anything again.
         */
        const val ROTATE_MS = 15_000L

        /** How long a working configuration keeps being used after 0x07 stops. */
        const val UNLOCK_MS = 120_000L
        const val RETRY_MS = 5_000L

        /** A status record is `07 19` plus 25 payload bytes. */
        const val STATUS_RECORD_LENGTH = 27
        const val STATUS_RECORD_BODY_LENGTH = 25

        val VARIANTS = listOf(
            // The proven setup for this Samsung stack: an Apple-company controller
            // filter with 500 ms batch delivery. Without batching, this phone drops
            // the 0x07 AirPods status advertisement completely (0 packets), and
            // the radar has no RSSI. Verified on the S24 Ultra: decodes 07 19 01
            // every few seconds with batching on.
            ScanVariant(
                "Apple filter, 500 ms batches",
                filter = FilterKind.APPLE_COMPANY,
                maxReports = true,
                reportDelayMs = 500L,
            ),
            // Plain open scan without controller filters: works on most phones
            // that do not need the batched Apple-filter path above.
            ScanVariant("plain open scan"),
            // Same batching with the narrower 07 19 filter, kept for phones
            // where the controller matches that pattern directly.
            ScanVariant(
                "proximity filter, 500 ms batches",
                filter = FilterKind.PROXIMITY_STATUS,
                maxReports = true,
                reportDelayMs = 500L,
            ),
            // Apple company filter with duplicate filtering off — receives every
            // Apple frame including multi-record blobs where 0x07 is not at offset 0.
            ScanVariant(
                "Apple filter, every advertisement",
                filter = FilterKind.APPLE_COMPANY,
                maxReports = true,
            ),
            // Controller-matched 07 19 proximity filter.
            ScanVariant(
                "proximity filter (controller), every advertisement",
                filter = FilterKind.PROXIMITY_STATUS,
                maxReports = true,
            ),
            ScanVariant("proximity filter (controller)", filter = FilterKind.PROXIMITY_STATUS),
            // Hardware filtering by company id, i.e. CAPod's default.
            ScanVariant("Apple hardware filter", filter = FilterKind.APPLE_COMPANY),
            ScanVariant("AirPods status filter", filter = FilterKind.AIRPODS_TYPE),
            // Delivery through the Bluetooth process instead of a binder callback.
            ScanVariant("broadcast callback scan", indirect = true),
            ScanVariant(
                "broadcast callback, Apple filter",
                filter = FilterKind.APPLE_COMPANY,
                indirect = true,
            ),
            ScanVariant("legacy-only open scan", legacyOnly = true),
        )
    }
}
