package com.podpal.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PodStateChargingTest {

    private fun buildStatusPacket(
        modelHi: Int = 0x0E,
        modelLo: Int = 0x20,
        status: Int = 0x20, // primaryIsLeft = true
        podByte: Int = 0x89, // primary = 90%, secondary = 80%
        flags: Int = 0x07, // case = 70%, none charging
        lidByte: Int = 0x00,
    ): ByteArray {
        val pkt = ByteArray(27)
        pkt[0] = 0x07
        pkt[1] = 0x19
        pkt[2] = 0x01
        pkt[3] = modelHi.toByte()
        pkt[4] = modelLo.toByte()
        pkt[5] = status.toByte()
        pkt[6] = podByte.toByte()
        pkt[7] = flags.toByte()
        pkt[8] = lidByte.toByte()
        return pkt
    }

    @Test
    fun unknownNibbleClearsPhantomChargingFlag() {
        // primary=0xF (unknown), secondary=0xF (unknown), case=0xF (unknown), ALL charging bits set (0x70)
        val pkt = buildStatusPacket(podByte = 0xFF, flags = 0x7F)
        val decoded = (AirPodsAdv.decode(pkt, "AA:BB:CC:DD:EE:FF", -50) as AdvResult.Decoded).state

        assertNull(decoded.left.percent)
        assertFalse(decoded.left.charging)
        assertNull(decoded.right.percent)
        assertFalse(decoded.right.charging)
        assertNull(decoded.caseBattery.percent)
        assertFalse(decoded.caseBattery.charging)
    }

    @Test
    fun podInEarCannotBeCharging() {
        // primaryIsLeft (0x20) + leftInEar (0x02) with primaryCharging bit (0x10) erroneously set
        val pkt = buildStatusPacket(status = 0x22, podByte = 0x89, flags = 0x17)
        val decoded = (AirPodsAdv.decode(pkt, "AA:BB:CC:DD:EE:FF", -50) as AdvResult.Decoded).state

        assertTrue(decoded.leftInEar)
        assertFalse(decoded.left.charging)
        assertEquals(90, decoded.left.percent)
        assertEquals(70, decoded.caseBattery.percent)
    }

    @Test
    fun validCaseChargingFlagIsDecoded() {
        // case=70% + caseCharging bit (0x40)
        val pkt = buildStatusPacket(status = 0x20, podByte = 0x89, flags = 0x47)
        val decoded = (AirPodsAdv.decode(pkt, "AA:BB:CC:DD:EE:FF", -50) as AdvResult.Decoded).state

        assertEquals(70, decoded.caseBattery.percent)
        assertTrue(decoded.caseBattery.charging)
        assertFalse(decoded.left.charging)
        assertFalse(decoded.right.charging)
    }
}
