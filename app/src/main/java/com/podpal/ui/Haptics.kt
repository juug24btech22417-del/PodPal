package com.podpal.ui

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import com.podpal.data.Prefs

/**
 * Tactile Apple-style haptic feedback helper using Android's predefined
 * hardware waveforms (EFFECT_TICK / EFFECT_CLICK / EFFECT_DOUBLE_CLICK)
 * with graceful view-haptic fallback.
 */
object Haptics {

    fun tick(view: View) {
        if (!Prefs(view.context).hapticsEnabled) return
        if (!vibrate(view.context, VibrationEffect.EFFECT_TICK)) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    fun tap(view: View) {
        if (!Prefs(view.context).hapticsEnabled) return
        if (!vibrate(view.context, VibrationEffect.EFFECT_CLICK)) {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }

    fun confirm(context: Context) {
        if (!Prefs(context).hapticsEnabled) return
        vibrate(context, VibrationEffect.EFFECT_DOUBLE_CLICK)
    }

    @Suppress("DEPRECATION")
    private fun vibrate(context: Context, effectId: Int): Boolean {
        return try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                context.getSystemService(Vibrator::class.java)
            } ?: return false
            if (!vibrator.hasVibrator()) return false
            vibrator.vibrate(VibrationEffect.createPredefined(effectId))
            true
        } catch (_: Exception) {
            false
        }
    }
}
