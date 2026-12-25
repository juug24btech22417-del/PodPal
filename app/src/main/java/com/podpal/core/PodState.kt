package com.podpal.core

/** One battery reading. A null [percent] means the pod is absent, in the case, or not reporting. */
data class Battery(val percent: Int?, val charging: Boolean = false) {
    fun text(): String = if (percent == null) "—" else "$percent%"

    companion object {
        val UNKNOWN = Battery(null, false)
    }
}

enum class Placement {
    IN_EAR,
    IN_CASE,
    OUTSIDE,
}

enum class AncMode {
    OFF,
    NOISE_CANCELLATION,
    TRANSPARENCY,
    ADAPTIVE,
}

/** Everything we can learn from a single Apple proximity-pairing advertisement or AAP session. */
data class PodState(
    val modelId: Int,
    val modelName: String,
    val left: Battery,
    val right: Battery,
    val caseBattery: Battery,
    val primaryIsLeft: Boolean,
    val leftInEar: Boolean,
    val rightInEar: Boolean,
    val lidOpen: Boolean?,
    val address: String,
    val rssi: Int,
    val updatedAt: Long,
    val leftPlacement: Placement = if (leftInEar) Placement.IN_EAR else Placement.OUTSIDE,
    val rightPlacement: Placement = if (rightInEar) Placement.IN_EAR else Placement.OUTSIDE,
    val ancMode: AncMode = AncMode.OFF,
    val colorCode: Int = -1,
    /** True when this BLE advertisement came from the case, not from a bud. */
    val bleFromCase: Boolean = false,
) {
    val wearingAny: Boolean get() = leftInEar || rightInEar

    val wearingBoth: Boolean get() = leftInEar && rightInEar

    val leftInCase: Boolean get() = leftPlacement == Placement.IN_CASE
    val rightInCase: Boolean get() = rightPlacement == Placement.IN_CASE
    val anyInCase: Boolean get() = leftInCase || rightInCase

    fun sameReadings(other: PodState?): Boolean = other != null &&
        other.left == left &&
        other.right == right &&
        other.caseBattery == caseBattery &&
        other.leftInEar == leftInEar &&
        other.rightInEar == rightInEar &&
        other.lidOpen == lidOpen &&
        other.leftPlacement == leftPlacement &&
        other.rightPlacement == rightPlacement &&
        other.ancMode == ancMode &&
        other.colorCode == colorCode
}

/** Result of decoding one manufacturer-data blob. */
sealed class AdvResult {
    data class Decoded(val state: PodState) : AdvResult()
    data class Rejected(val reason: String) : AdvResult()

    /**
     * A type 0x07 frame whose first payload byte is 0x00: the discoverable /
     * handshake frame. It names the model but has no status block, so there is
     * no battery to read. Reported instead of rejected so the screen can say
     * "your AirPods are here, they just are not reporting" rather than pretend
     * nothing arrived.
     */
    data class PairingMode(val modelId: Int, val modelName: String) : AdvResult()
}

/**
 * Decoder for Apple's BLE "proximity pairing" manufacturer data
 * (company id 0x004C, message type 0x07).
 *
 * Pod advertisement, 27 bytes total:
 *
 *   0        07            message type
 *   1        19            length of the remainder (25)
 *   2        01            status prefix; 00 = pairing/handshake frame, 0x07 = identity frame
 *   3-4      model id      big endian, e.g. 0E 20 = AirPods Pro
 *   5        status        bit1 primary in ear, bit2 both in ear,
 *                          bit3 secondary in ear, bit4 one pod in case,
 *                          bit5 primary is left, bit6 this pod in case
 *   6        pod battery   low nibble primary, high nibble secondary
 *   7        case/flags    low nibble case battery,
 *                          0x10 primary charging, 0x20 secondary charging,
 *                          0x40 case charging
 *   8        lid           bits 0-2 open counter, bit3 = lid shut
 *   9        colour
 *   10       connection state
 *   11-26    encrypted tail (not used here)
 */
object AirPodsAdv {

    const val APPLE_COMPANY_ID = 0x004C

    const val TYPE_PROXIMITY = 0x07
    private const val LEN_CASE = 0x11

    /**
     * First payload byte of a decodable status broadcast.
     *
     * CAPod gates on this for the same reason: pods also emit type 0x07 frames
     * that do not use the cleartext status layout at all (0x00 from the
     * discoverable state, 0x07 from the identity address while connecting,
     * CAPod issue #603). Their bytes are garbage at the status offsets, and
     * reading them produces impossible battery values and ghost devices.
     */
    private const val PREFIX_STATUS = 0x01
    private const val PREFIX_PAIRING = 0x00

    /**
     * Fields we actually read end at index 8 (the lid byte).
     *
     * The nominal packet is 27 bytes including Apple's 2-byte company id, so 25
     * once Android has stripped it, but AirPods firmware has shipped 24-byte and
     * other variants of the same fixed-offset layout. Sizes are therefore not
     * checked against a constant: only the type and the offsets matter.
     */
    private const val MIN_FIELDS = 9

    /**
     * Apple message type of a manufacturer-data blob, with the optional company
     * id prefix removed. Null when the blob is empty.
     */
    fun messageType(data: ByteArray?): Int? {
        val bytes = body(data) ?: return null
        if (bytes.isEmpty()) return null
        return bytes.u8(0)
    }

    /**
     * Splits a manufacturer-data blob into its individual Continuity messages.
     *
     * Apple puts more than one message in the same manufacturer data: the
     * encoding is a sequence of `type (1 byte) · length (1 byte) · payload`
     * records, not a single record. A device that is both being located and
     * reporting status sends 0x12 followed by 0x07, and reading only the first
     * record makes the status look absent. CAPod walks the whole sequence for
     * exactly this reason.
     *
     * Each returned array is one message, `type, length, payload…`, which is the
     * same shape [decode] expects.
     */
    fun messages(data: ByteArray?): List<ByteArray> {
        val bytes = body(data) ?: return emptyList()
        val out = ArrayList<ByteArray>(2)
        var at = 0
        while (at + 1 < bytes.size) {
            val length = bytes.u8(at + 1)
            val end = at + 2 + length
            // A truncated trailing record is dropped rather than guessed at.
            if (end > bytes.size) break
            out.add(bytes.copyOfRange(at, end))
            at = end
        }
        return out
    }

    /** Same as [decode] but without any of the field checks; strips 4C 00 only. */
    private fun body(data: ByteArray?): ByteArray? {
        if (data == null || data.isEmpty()) return null
        return if (data.size >= 2 && data.u8(0) == 0x4C && data.u8(1) == 0x00) {
            data.copyOfRange(2, data.size)
        } else {
            data
        }
    }

    fun parse(
        data: ByteArray?,
        address: String,
        rssi: Int,
        now: Long = System.currentTimeMillis(),
    ): PodState? = (decode(data, address, rssi, now) as? AdvResult.Decoded)?.state

    /** Same as [parse] but explains why a packet was not usable. */
    fun decode(
        data: ByteArray?,
        address: String,
        rssi: Int,
        now: Long = System.currentTimeMillis(),
    ): AdvResult {
        if (data == null || data.isEmpty()) return AdvResult.Rejected("no payload")

        // Some stacks hand back the company id as well. Drop it if present.
        val bytes = body(data)
        if (bytes == null || bytes.isEmpty()) {
            return AdvResult.Rejected("Apple packet with no body")
        }

        // A blob can hold several records; the status one does not have to be
        // first, so pull the 0x07 record out wherever it sits.
        val pkt = messages(bytes).firstOrNull { it.u8(0) == TYPE_PROXIMITY }
            ?: run {
                // Type is checked before size so the diagnostics report what the
                // packet actually is instead of "short packet" for every broadcast.
                return AdvResult.Rejected("Apple message type 0x%02X".format(bytes.u8(0)))
            }
        if (pkt.size < MIN_FIELDS) {
            return AdvResult.Rejected("proximity packet only ${pkt.size} bytes")
        }

        // 0x11 is the case-only broadcast: no battery fields to read.
        if (pkt.u8(1) == LEN_CASE) return AdvResult.Rejected("case-only broadcast")

        when (pkt.u8(2)) {
            PREFIX_STATUS -> Unit
            PREFIX_PAIRING -> {
                // The model sits at the same offsets in this frame, everything
                // after it is the pairing address and random. Naming the model
                // is all that can honestly be extracted.
                val modelId = if (pkt.size >= 5) (pkt.u8(3) shl 8) or pkt.u8(4) else -1
                val modelName = if (modelId < 0) "AirPods" else PodModels.nameOf(modelId)
                return AdvResult.PairingMode(modelId, modelName)
            }

            else -> return AdvResult.Rejected(
                "frame without status block (prefix 0x%02X)".format(pkt.u8(2)),
            )
        }

        val modelId = (pkt.u8(3) shl 8) or pkt.u8(4)
        val status = pkt.u8(5)
        val podByte = pkt.u8(6)
        val flags = pkt.u8(7)
        val lidByte = pkt.u8(8)

        val primaryIsLeft = status and 0x20 != 0
        val flipped = !primaryIsLeft
        val primaryCharging = flags and 0x10 != 0
        val secondaryCharging = flags and 0x20 != 0
        val caseCharging = flags and 0x40 != 0

        val primaryPct = percent(podByte and 0x0F)
        val secondaryPct = percent((podByte shr 4) and 0x0F)
        val casePct = percent(flags and 0x0F)

        val primaryBattery = Battery(primaryPct, primaryPct != null && primaryCharging)
        val secondaryBattery = Battery(secondaryPct, secondaryPct != null && secondaryCharging)
        val caseBattery = Battery(casePct, casePct != null && caseCharging)

        val thisPodInCase = status and 0x40 != 0
        val onePodInCase = status and 0x10 != 0
        val bothPodsInCase = status and 0x04 != 0

        // The in-ear bits are ordered primary/secondary like the battery
        // nibbles, and they are flipped a second time by the pod that is
        // sitting in the case (CAPod: areValuesFlipped xor isThisPodInThecase).
        // Skipping that xor reports left as in ear while the right one is worn.
        val inEarFlipped = flipped xor thisPodInCase
        val leftInEar = if (inEarFlipped) status and 0x08 != 0 else status and 0x02 != 0
        val rightInEar = if (inEarFlipped) status and 0x02 != 0 else status and 0x08 != 0

        // A pod physically seated in the ear cannot be charging.
        val rawLeft = if (primaryIsLeft) primaryBattery else secondaryBattery
        val rawRight = if (primaryIsLeft) secondaryBattery else primaryBattery
        val leftBattery = if (leftInEar) rawLeft.copy(charging = false) else rawLeft
        val rightBattery = if (rightInEar) rawRight.copy(charging = false) else rawRight

        // The lid byte is only meaningful when the broadcasting pod is in the
        // case, or when both pods are. An out-of-case pod sends a stale lid
        // byte that reads as a permanently open lid (CAPod reports UNKNOWN).
        val lidOpen = if (thisPodInCase || bothPodsInCase) (lidByte and 0x08) == 0 else null
        val colorCode = if (pkt.size > 9) pkt.u8(9) else -1

        return AdvResult.Decoded(
            PodState(
                modelId = modelId,
                modelName = PodModels.nameOf(modelId),
                left = leftBattery,
                right = rightBattery,
                caseBattery = caseBattery,
                primaryIsLeft = primaryIsLeft,
                leftInEar = leftInEar,
                rightInEar = rightInEar,
                lidOpen = lidOpen,
                address = address,
                rssi = rssi,
                updatedAt = now,
                colorCode = colorCode,
                bleFromCase = thisPodInCase || bothPodsInCase,
            ),
        )
    }

    /**
     * Nibble encoding, as CAPod decodes it: 0-9 is 0-90%, 0xA is 100%, 0xF
     * means absent/unknown, and the rarely seen 0xB-0xE are clamped to 100%
     * rather than hidden.
     */
    private fun percent(nibble: Int): Int? = when (nibble) {
        15 -> null
        in 10..14 -> 100
        else -> nibble * 10
    }

    private fun ByteArray.u8(index: Int): Int = this[index].toInt() and 0xFF
}
