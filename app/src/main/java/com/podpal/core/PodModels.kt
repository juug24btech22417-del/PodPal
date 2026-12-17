package com.podpal.core

import com.podpal.R

/**
 * Bluetooth LE model identifiers Apple advertises in the proximity-pairing
 * message (two bytes, big-endian, always ending in 0x20).
 */
data class PodModel(
    val id: Int,
    val name: String,
    val hasAnc: Boolean = false,
    val hasAdaptive: Boolean = false,
    val isSingleHeadset: Boolean = false,
    val hasCaseSpeaker: Boolean = false,
    val leftIcon: Int = R.drawable.pod_pro_left,
    val rightIcon: Int = R.drawable.pod_pro_right,
    val caseIcon: Int = R.drawable.pod_pro_case,
    val singleIcon: Int = R.drawable.pod_max,
)

object PodModels {

    val AIRPODS_PRO_1 = 0x0E20

    val all: List<PodModel> = listOf(
        PodModel(
            0x0220, "AirPods (1st gen)", hasAnc = false,
            leftIcon = R.drawable.pod_gen1_left, rightIcon = R.drawable.pod_gen1_right, caseIcon = R.drawable.pod_gen1_case,
        ),
        PodModel(
            0x0F20, "AirPods (2nd gen)", hasAnc = false,
            leftIcon = R.drawable.pod_gen1_left, rightIcon = R.drawable.pod_gen1_right, caseIcon = R.drawable.pod_gen1_case,
        ),
        PodModel(
            0x1320, "AirPods (3rd gen)", hasAnc = false,
            leftIcon = R.drawable.pod_gen3_left, rightIcon = R.drawable.pod_gen3_right, caseIcon = R.drawable.pod_gen3_case,
        ),
        PodModel(
            0x1920, "AirPods (4th gen)", hasAnc = false,
            leftIcon = R.drawable.pod_gen4_left, rightIcon = R.drawable.pod_gen4_right, caseIcon = R.drawable.pod_gen4_case,
        ),
        PodModel(
            0x1B20, "AirPods 4 (ANC)", hasAnc = true, hasAdaptive = true, hasCaseSpeaker = true,
            leftIcon = R.drawable.pod_gen4_left, rightIcon = R.drawable.pod_gen4_right, caseIcon = R.drawable.pod_gen4_case,
        ),
        PodModel(
            AIRPODS_PRO_1, "AirPods Pro (1st gen)", hasAnc = true,
            leftIcon = R.drawable.pod_pro_left, rightIcon = R.drawable.pod_pro_right, caseIcon = R.drawable.pod_pro_case,
        ),
        PodModel(
            0x1420, "AirPods Pro (2nd gen)", hasAnc = true, hasAdaptive = true, hasCaseSpeaker = true,
            leftIcon = R.drawable.pod_pro_left, rightIcon = R.drawable.pod_pro_right, caseIcon = R.drawable.pod_pro_case,
        ),
        PodModel(
            0x2420, "AirPods Pro 2 (USB-C)", hasAnc = true, hasAdaptive = true, hasCaseSpeaker = true,
            leftIcon = R.drawable.pod_pro_left, rightIcon = R.drawable.pod_pro_right, caseIcon = R.drawable.pod_pro_case,
        ),
        PodModel(
            0x0A20, "AirPods Max", hasAnc = true, isSingleHeadset = true,
            singleIcon = R.drawable.pod_max,
        ),
        PodModel(
            0x1F20, "AirPods Max (USB-C)", hasAnc = true, isSingleHeadset = true,
            singleIcon = R.drawable.pod_max,
        ),
        PodModel(0x0B20, "Powerbeats Pro"),
        PodModel(0x1120, "Beats Fit Pro", hasAnc = true),
        PodModel(0x1020, "Beats Studio Buds", hasAnc = true),
        PodModel(0x1720, "Beats Studio Pro", hasAnc = true, isSingleHeadset = true, singleIcon = R.drawable.pod_max),
        PodModel(0x1220, "Beats Studio Buds +", hasAnc = true),
        PodModel(0x0C20, "Beats Solo Pro", hasAnc = true, isSingleHeadset = true, singleIcon = R.drawable.pod_max),
    )

    /** 0 means "match any Apple audio device". */
    const val ANY = 0

    fun byId(id: Int): PodModel? = all.firstOrNull { it.id == id }

    fun nameOf(id: Int): String = byId(id)?.name ?: "AirPods (%04X)".format(id)

    /** Resolves Apple hardware model numbers (from AAP 0x001D) to [PodModel]. */
    fun byModelNumber(modelNumber: String?): PodModel? {
        val code = modelNumber?.trim()?.uppercase() ?: return null
        val id = when (code) {
            "A1523", "A1722" -> 0x0220
            "A2031", "A2032" -> 0x0F20
            "A2564", "A2565" -> 0x1320
            "A3050", "A3053", "A3054" -> 0x1920
            "A3055", "A3056", "A3057" -> 0x1B20
            "A2083", "A2084" -> AIRPODS_PRO_1
            "A2698", "A2699", "A2931" -> 0x1420
            "A3047", "A3048", "A3049" -> 0x2420
            "A2096" -> 0x0A20
            "A3184" -> 0x1F20
            "A2047", "A2048" -> 0x0B20
            "A2576", "A2577" -> 0x1120
            "A2512", "A2513" -> 0x1020
            "A2871", "A2872" -> 0x1220
            "A2924" -> 0x1720
            "A1881" -> 0x0C20
            else -> return null
        }
        return byId(id)
    }

    /** Infers the closest [PodModel] from a Bluetooth/device name when [modelId] is unknown. */
    fun inferFromName(name: String?): PodModel? {
        val label = name?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val id = when {
            label.contains("Beats Studio Pro", ignoreCase = true) -> 0x1720
            label.contains("Beats Solo Pro", ignoreCase = true) -> 0x0C20
            label.contains("Beats Fit Pro", ignoreCase = true) -> 0x1120
            label.contains("Beats Studio Buds +", ignoreCase = true) -> 0x1220
            label.contains("Beats Studio Buds", ignoreCase = true) -> 0x1020
            label.contains("Powerbeats Pro", ignoreCase = true) -> 0x0B20
            label.contains("Max", ignoreCase = true) -> 0x0A20
            label.contains("Pro 2", ignoreCase = true) || label.contains("Pro (2", ignoreCase = true) -> 0x1420
            label.contains("Pro", ignoreCase = true) -> AIRPODS_PRO_1
            label.contains("4", ignoreCase = true) && label.contains("ANC", ignoreCase = true) -> 0x1B20
            label.contains("AirPods 4", ignoreCase = true) || label.contains("(4th", ignoreCase = true) -> 0x1920
            label.contains("AirPods 3", ignoreCase = true) || label.contains("(3rd", ignoreCase = true) -> 0x1320
            label.contains("AirPods 2", ignoreCase = true) || label.contains("(2nd", ignoreCase = true) -> 0x0F20
            label.contains("AirPods", ignoreCase = true) -> 0x0220
            else -> return null
        }
        return byId(id)
    }
}
