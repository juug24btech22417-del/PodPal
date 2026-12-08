package com.podpal.core

/**
 * Hardware and firmware metadata reported by AirPods over AAP (command 0x001D).
 */
data class PodDeviceInfo(
    val name: String,
    val modelNumber: String,
    val manufacturer: String,
    val serialNumber: String,
    val firmwareVersion: String,
    val hardwareVersion: String?,
    val leftSerial: String?,
    val rightSerial: String?,
    val marketingVersion: String?,
    val leftFirstPairedSec: Long?,
    val rightFirstPairedSec: Long?,
)

object DeviceInfoParser {

    private const val UUID_LEN = 17

    fun parse(data: ByteArray): PodDeviceInfo? {
        if (data.size < 10) return null
        var offset = skipBinaryHeader(data)
        if (offset >= data.size) return null

        val strings = mutableListOf<String>()
        while (strings.size < 11 && offset < data.size) {
            while (offset < data.size && data[offset] == 0x00.toByte()) offset++
            if (offset >= data.size) break
            val segStart = offset
            while (offset < data.size && data[offset] != 0x00.toByte()) offset++
            strings.add(String(data, segStart, offset - segStart, Charsets.UTF_8))
        }
        if (strings.size < 4) return null

        while (offset < data.size && data[offset] == 0x00.toByte()) offset++

        if (offset + UUID_LEN <= data.size) offset += UUID_LEN
        if (offset + UUID_LEN <= data.size) offset += UUID_LEN

        val trailing = mutableListOf<String>()
        while (trailing.size < 2 && offset < data.size) {
            while (offset < data.size && data[offset] == 0x00.toByte()) offset++
            if (offset >= data.size) break
            val segStart = offset
            while (offset < data.size && data[offset] != 0x00.toByte()) offset++
            trailing.add(String(data, segStart, offset - segStart, Charsets.UTF_8))
        }

        val activeFirmware = strings.getOrElse(4) { "" }
        return PodDeviceInfo(
            name = strings.getOrElse(0) { "" },
            modelNumber = strings.getOrElse(1) { "" },
            manufacturer = strings.getOrElse(2) { "" },
            serialNumber = strings.getOrElse(3) { "" },
            firmwareVersion = activeFirmware,
            hardwareVersion = strings.getOrNull(6)?.takeIf { it.isNotBlank() },
            leftSerial = strings.getOrNull(8)?.takeIf { it.isNotBlank() },
            rightSerial = strings.getOrNull(9)?.takeIf { it.isNotBlank() },
            marketingVersion = strings.getOrNull(10)?.takeIf { it.isNotBlank() },
            leftFirstPairedSec = trailing.getOrNull(0)?.toLongOrNull(),
            rightFirstPairedSec = trailing.getOrNull(1)?.toLongOrNull(),
        )
    }

    private fun skipBinaryHeader(data: ByteArray): Int {
        var offset = 0
        while (offset < data.size) {
            val b = data[offset].toInt() and 0xFF
            if (b in 0x20..0x7E) return offset
            offset++
        }
        return data.size
    }
}
