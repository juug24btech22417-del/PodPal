package com.podpal.core

/**
 * Bluetooth LE model identifiers Apple advertises in the proximity-pairing
 * message (two bytes, big-endian, always ending in 0x20).
 */
data class PodModel(val id: Int, val name: String, val hasAnc: Boolean = false)

object PodModels {

    val AIRPODS_PRO_1 = 0x0E20

    val all: List<PodModel> = listOf(
        PodModel(0x0220, "AirPods (1st gen)"),
        PodModel(0x0F20, "AirPods (2nd gen)"),
        PodModel(0x1320, "AirPods (3rd gen)"),
        PodModel(0x1920, "AirPods (4th gen)"),
        PodModel(0x1B20, "AirPods 4 (ANC)", hasAnc = true),
        PodModel(AIRPODS_PRO_1, "AirPods Pro (1st gen)", hasAnc = true),
        PodModel(0x1420, "AirPods Pro (2nd gen)", hasAnc = true),
        PodModel(0x2420, "AirPods Pro 2 (USB-C)", hasAnc = true),
        PodModel(0x0A20, "AirPods Max", hasAnc = true),
        PodModel(0x1F20, "AirPods Max (USB-C)", hasAnc = true),
        PodModel(0x0B20, "Powerbeats Pro"),
        PodModel(0x1120, "Beats Fit Pro", hasAnc = true),
        PodModel(0x1020, "Beats Studio Buds", hasAnc = true),
        PodModel(0x1720, "Beats Studio Pro", hasAnc = true),
        PodModel(0x1220, "Beats Studio Buds +", hasAnc = true),
        PodModel(0x0C20, "Beats Solo Pro", hasAnc = true),
    )

    /** 0 means "match any Apple audio device". */
    const val ANY = 0

    fun byId(id: Int): PodModel? = all.firstOrNull { it.id == id }

    fun nameOf(id: Int): String = byId(id)?.name ?: "AirPods (%04X)".format(id)
}
