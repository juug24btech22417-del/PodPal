package com.podpal.ui

import android.widget.ImageView
import com.podpal.R
import com.podpal.core.PodModel

/** Scalable artwork for large displays. Widgets keep their compact bitmap resources. */
internal object ProductArt {
    fun pair(model: PodModel?, left: ImageView, right: ImageView, case: ImageView) {
        val illustration = when (model?.leftIcon) {
            R.drawable.pod_gen1_left -> R.drawable.studio_classic
            R.drawable.pod_gen3_left -> R.drawable.studio_open
            R.drawable.pod_gen4_left -> R.drawable.studio_open4
            else -> R.drawable.studio_bud
        }
        left.setImageResource(illustration)
        right.setImageResource(illustration)
        right.rotationY = 180f
        case.setImageResource(if (classic(model)) R.drawable.pod_gen1_case else R.drawable.studio_case)
    }

    fun classic(model: PodModel?) = model?.caseIcon == R.drawable.pod_gen1_case

    fun headset(model: PodModel?): Int = when (model?.id) {
        0x0A20, 0x1F20 -> R.drawable.studio_max
        else -> model?.singleIcon ?: R.drawable.pod_max
    }
}
