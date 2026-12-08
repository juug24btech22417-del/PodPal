package com.podpal.core

import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.widget.ImageView

/**
 * Maps Apple's BLE proximity-pairing color byte (offset 9 in 0x07 0x19 frames)
 * to authentic anodized finishes for over-ear headsets (AirPods Max, Beats).
 *
 * Because the base `pod_max` asset is neutral silver/white studio artwork,
 * applying [PorterDuff.Mode.MULTIPLY] preserves 3D shading, specular metallic
 * highlights, and mesh texture while accurately rendering the connected color.
 */
object PodColors {

    fun tintFor(colorCode: Int): Int? = when (colorCode) {
        0x00, 0x06, -1 -> null // Silver / White / Default
        0x01, 0x05, 0x09 -> 0xFF6B7078.toInt() // Space Gray / Black
        0x02 -> 0xFFC95A5A.toInt() // Red
        0x03, 0x0A, 0x0B -> 0xFF8EB8D8.toInt() // Sky Blue / Blue
        0x04, 0x08 -> 0xFFE6A2A6.toInt() // Pink / Rose Gold
        0x07, 0x17 -> 0xFFEFE6D6.toInt() // Starlight / Gold
        0x0C -> 0xFFE6D48A.toInt() // Yellow
        0x0D, 0x0E -> 0xFF9CB8A0.toInt() // Green
        0x12 -> 0xFFB7ADD2.toInt() // Purple
        0x13 -> 0xFFE5A47C.toInt() // Orange
        0x16 -> 0xFF474E5C.toInt() // Midnight
        else -> null
    }

    fun applyHeadsetTint(view: ImageView, model: PodModel?, colorCode: Int) {
        if (model?.isSingleHeadset != true) {
            view.clearColorFilter()
            return
        }
        val tint = tintFor(colorCode)
        if (tint != null) {
            view.colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.MULTIPLY)
        } else {
            view.clearColorFilter()
        }
    }
}
