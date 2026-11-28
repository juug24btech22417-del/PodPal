package com.podpal.core

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicIntegerArray

/**
 * Live counters for the diagnostics line on the main screen.
 *
 * Without this the app can only say "waiting", which is the same message
 * whether the radio is dead, the AirPods are quiet, or the packets are being
 * rejected. [lastReject] carries the actual reason.
 *
 * The important number is [proximity]: other Apple devices (phones, watches,
 * AirTags) broadcast constantly, so "Apple packets arrive" proves nothing about
 * the AirPods. Only a type 0x07 packet is AirPods status.
 */
object ScanStats {

    @Volatile
    var running = false

    /** Why scanning is not running, in words for the user. */
    @Volatile
    var error: String? = null

    /** Which scan configuration is live right now, for the diagnostics line. */
    @Volatile
    var config: String? = null

    /** Every BLE packet seen, Apple or not. */
    val total = AtomicInteger(0)

    /** Packets carrying Apple manufacturer data (company id 0x004C). */
    val apple = AtomicInteger(0)

    /** Packets that decoded to a full AirPods state. */
    val decoded = AtomicInteger(0)

    /** Apple type 0x07 packets, i.e. what the AirPods actually broadcast. */
    val proximity = AtomicInteger(0)

    /**
     * Type 0x07 frames that are the discoverable/handshake frame instead of the
     * status frame. They prove the pods are being heard, but carry no battery.
     */
    val pairingMode = AtomicInteger(0)

    /** Model name last seen in such a frame, e.g. "AirPods Pro". */
    @Volatile
    var lastPairingModel: String? = null

    /** Why the last proximity packet was rejected. */
    @Volatile
    var lastReject: String? = null

    /** Progress of the direct AAP connection, which does not use the scan at all. */
    @Volatile
    var aapStatus: String? = null

    /**
     * Classic-link state of the paired pods. Apple's pods only broadcast the full
     * status frame while they are connected to this phone, so this line explains
     * a stream of pairing frames without any battery in them.
     */
    @Volatile
    var linkStatus: String? = null

    /**
     * One line per scan configuration that has been tried, with what it managed
     * to deliver before being switched away from.
     *
     * Without this the screen can only say "nothing decoded", which is the same
     * message whether the controller rejected the filter, delivered nothing, or
     * delivered packets that were not status frames. Those three need different
     * fixes, so they have to be visible.
     */
    private val configHistory = ArrayDeque<String>()

    @Synchronized
    fun closeConfig(label: String, packets: Int, proximity: Int, decoded: Int, error: String?) {
        val line = "$label — $packets pkt, $proximity×0x07, $decoded decoded" +
            (error?.let { " · $it" } ?: "")
        if (configHistory.lastOrNull() == line) return
        configHistory.addLast(line)
        while (configHistory.size > 5) configHistory.removeFirst()
    }

    @Synchronized
    fun configHistorySummary(): String = configHistory.joinToString("\n")

    /** Hex of the last Apple packet, so a reject can be checked byte by byte. */
    @Volatile
    var lastAppleHex: String? = null

    /** Hex of the last type 0x07 packet, which is the one that matters. */
    @Volatile
    var lastProximityHex: String? = null

    /** Wall clock of the last type 0x07 packet, 0 if none since the last reset. */
    @Volatile
    var lastProximityAt = 0L

    /**
     * The last Apple payloads, byte for byte.
     *
     * Everything else on this screen is a summary, and a summary cannot answer
     * "is the 0x07 record inside a blob whose first record is 0x12?" — which is
     * exactly the question a screenshot has to settle without a cable.
     */
    private val raw = ArrayDeque<String>()

    @Synchronized
    fun recordRaw(type: Int, rssi: Int, hex: String) {
        val line = "0x%02X @%d dBm  %s".format(type, rssi, hex)
        if (raw.lastOrNull() == line) return
        raw.addLast(line)
        while (raw.size > 8) raw.removeFirst()
    }

    @Synchronized
    fun rawSummary(): String = raw.joinToString("\n")

    /** Counts of each Apple message type seen, e.g. 0x10, 0x0C, 0x12. */
    private val types = AtomicIntegerArray(256)

    fun countType(type: Int) {
        if (type in 0..255) types.incrementAndGet(type)
    }

    /** "0x10 ×120 · 0x0C ×40" for the types actually seen, busiest first. */
    fun typeSummary(limit: Int = 4): String {
        val seen = (0..255)
            .map { it to types.get(it) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(limit)
        return seen.joinToString(" · ") { "0x%02X ×%d".format(it.first, it.second) }
    }

    fun reset() {
        total.set(0)
        apple.set(0)
        decoded.set(0)
        proximity.set(0)
        pairingMode.set(0)
        lastPairingModel = null
        config = null
        aapStatus = null
        linkStatus = null
        synchronized(this) { configHistory.clear() }
        for (i in 0..255) types.set(i, 0)
        lastReject = null
        lastAppleHex = null
        lastProximityHex = null
        lastProximityAt = 0
        synchronized(this) { raw.clear() }
        NearbyLog.clear()
    }
}

/** One BLE advertiser seen while scanning, for the "what is actually nearby" list. */
data class NearbyDevice(
    val address: String,
    val name: String?,
    val rssi: Int,
    val appleType: Int?,
    val model: String?,
    val lastSeen: Long,
) {
    /** Something short enough for one diagnostics line. */
    fun label(): String {
        val who = when {
            !name.isNullOrBlank() -> name
            model != null -> model
            else -> "device " + address.takeLast(5)
        }
        return who
    }

    /**
     * What this advertiser is carrying. "no Apple data" matters: an advertiser
     * this close with no Apple payload means the phone is hearing the device but
     * the payload is being stripped, which is a different problem from silence.
     */
    fun typeLabel(): String = when {
        model != null -> model
        appleType != null -> "Apple 0x%02X".format(appleType)
        else -> "no Apple data"
    }
}

/**
 * Bounded list of nearby advertisers. Kept so a silent "waiting" screen can be
 * told apart from "the AirPods are not advertising at all": if they are in
 * range but quiet, the nearest device is a strong signal that is not 0x07.
 */
object NearbyLog {

    private const val MAX = 40

    private val entries = LinkedHashMap<String, NearbyDevice>()

    /** Distinct addresses seen since the last reset, including ones evicted. */
    private var distinct = 0

    @Synchronized
    fun record(device: NearbyDevice) {
        // A busy room re-reports the same address many times a second. Updating
        // the map on each one is pure overhead in the scan callback, so nothing
        // changes for a reading that is under a second old and within 3 dBm.
        val existing = entries[device.address]
        if (existing != null &&
            device.lastSeen - existing.lastSeen < 1_000 &&
            kotlin.math.abs(existing.rssi - device.rssi) < 3
        ) {
            return
        }
        if (existing == null) distinct++
        entries.remove(device.address)
        entries[device.address] = device
        while (entries.size > MAX) {
            val oldest = entries.keys.firstOrNull() ?: break
            entries.remove(oldest)
        }
    }

    @Synchronized
    fun snapshot(): List<NearbyDevice> = entries.values.toList()

    /** How many distinct advertisers the radio reported, not just the kept ones. */
    @Synchronized
    fun distinctCount(): Int = distinct

    @Synchronized
    fun clear() {
        entries.clear()
        distinct = 0
    }
}
