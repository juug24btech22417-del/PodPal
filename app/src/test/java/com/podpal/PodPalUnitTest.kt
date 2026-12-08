package com.podpal

import com.podpal.core.AdvResult
import com.podpal.core.AirPodsAdv
import com.podpal.core.Battery
import com.podpal.core.DeviceInfoParser
import com.podpal.core.Placement
import com.podpal.core.PodModels
import com.podpal.core.PodState
import com.podpal.core.SmartBatteryEstimator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PodPalUnitTest {

    @Test
    fun airPodsAdv_decodesValidProximityPacket() {
        // 07 19 01 0E 20 <status=0x22: primaryIsLeft=1, primaryInEar=1> <pod=0x98> <flags=0x47: caseChg=1, case=70%> <lid=0x08>
        val payload = byteArrayOf(
            0x07, 0x19, 0x01, 0x0E, 0x20,
            0x22, // primaryIsLeft (0x20) + primaryInEar (0x02)
            0x98.toByte(), // secondary=90%, primary=80%
            0x47, // case charging (0x40) + case=70%
            0x08, // lid closed
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        )
        val result = AirPodsAdv.decode(payload, "00:11:22:33:44:55", -55, now = 1000L)
        assertTrue(result is AdvResult.Decoded)
        val state = (result as AdvResult.Decoded).state
        assertEquals(PodModels.AIRPODS_PRO_1, state.modelId)
        assertEquals(80, state.left.percent)
        assertEquals(90, state.right.percent)
        assertEquals(70, state.caseBattery.percent)
        assertTrue(state.caseBattery.charging)
        assertTrue(state.leftInEar)
        assertFalse(state.rightInEar)
    }

    @Test
    fun airPodsAdv_rejectsShortAndPairingFrames() {
        val shortRes = AirPodsAdv.decode(byteArrayOf(0x07, 0x03, 0x01), "AA:BB", -60)
        assertTrue(shortRes is AdvResult.Rejected)

        val pairing = byteArrayOf(
            0x07, 0x0F, 0x00, 0x0E, 0x20,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        )
        val pairRes = AirPodsAdv.decode(pairing, "AA:BB", -60)
        assertTrue(pairRes is AdvResult.PairingMode)
    }

    @Test
    fun smartBatteryEstimator_baselineAndLiveSlope() {
        val est = SmartBatteryEstimator("left", SmartBatteryEstimator.BUD_BASELINE_MINUTES)
        assertNull(est.estimate(0))
        val baseline = est.estimate(80)
        assertNotNull(baseline)
        assertTrue(baseline!!.contains("3h"))

        // Simulate 3 real drops: 90% -> 88% -> 86% over 12 minutes (1% per 3 min => 86% ~ 258m = 4h 18m)
        est.record(90, 0L)
        est.record(88, 6 * 60_000L)
        est.record(86, 12 * 60_000L)
        val live = est.estimate(86)
        assertNotNull(live)
        assertTrue(live!!.contains("4h"))
    }

    @Test
    fun podState_wearingAndPlacementHelpers() {
        val state = PodState(
            modelId = PodModels.AIRPODS_PRO_1,
            modelName = "AirPods Pro",
            left = Battery(80, false),
            right = Battery(85, true),
            caseBattery = Battery(50, false),
            primaryIsLeft = true,
            leftInEar = true,
            rightInEar = false,
            lidOpen = true,
            address = "AAP",
            rssi = 0,
            updatedAt = 1234L,
            leftPlacement = Placement.IN_EAR,
            rightPlacement = Placement.IN_CASE,
        )
        assertTrue(state.wearingAny)
        assertFalse(state.wearingBoth)
        assertFalse(state.leftInCase)
        assertTrue(state.rightInCase)
        assertTrue(state.anyInCase)
    }

    @Test
    fun deviceInfoParser_decodesMetadataAndBondedTimestamps() {
        val header = byteArrayOf(0x02, 0x00, 0x00, 0x04, 0x00)
        val strings = listOf(
            "Dhruv's AirPods Pro", // 0 name
            "A2084",               // 1 modelNumber
            "Apple Inc.",          // 2 manufacturer
            "GX6D1234LKKT",        // 3 serialNumber
            "6F21",                // 4 firmwareVersion (build)
            "6F21",                // 5 pending/alt firmware
            "1.0",                 // 6 hardwareVersion
            "com.apple.accessory", // 7 eaProtocol
            "L1234567",            // 8 leftSerial
            "R7654321",            // 9 rightSerial
            "6F21",                // 10 marketingVersion
        ).joinToString("\u0000").toByteArray(Charsets.UTF_8) + byteArrayOf(0x00)
        val uuids = ByteArray(34) { 0x11 }
        val paired = "1700000000\u00001700000500\u0000".toByteArray(Charsets.UTF_8)

        val info = DeviceInfoParser.parse(header + strings + uuids + paired)
        assertNotNull(info)
        assertEquals("A2084", info!!.modelNumber)
        assertEquals("Apple Inc.", info.manufacturer)
        assertEquals("GX6D1234LKKT", info.serialNumber)
        assertEquals("6F21", info.firmwareVersion)
        assertEquals("1.0", info.hardwareVersion)
        assertEquals("L1234567", info.leftSerial)
        assertEquals("R7654321", info.rightSerial)
        assertEquals(1700000000L, info.leftFirstPairedSec)
        assertEquals(1700000500L, info.rightFirstPairedSec)
    }
}
