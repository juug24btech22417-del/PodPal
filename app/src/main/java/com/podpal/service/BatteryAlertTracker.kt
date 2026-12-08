package com.podpal.service

import com.podpal.core.PodModels
import com.podpal.core.PodState

/**
 * Tracks per-component low-battery (<= 20%, discharging) and case-full (100%,
 * charging) alert triggers with cooldowns and hysteresis so alerts fire once
 * when thresholds are crossed without spamming or firing while charging.
 */
class BatteryAlertTracker(
    private val lowThreshold: Int = 20,
    private val lowResetThreshold: Int = 25,
    private val lowCooldownMs: Long = 30 * 60 * 1000L,
) {
    private val lastLowAt = mutableMapOf<String, Long>()
    private var caseFullNotified = false

    data class LowItem(val label: String, val percent: Int)

    fun evaluateLowBattery(
        state: PodState,
        nowMs: Long,
        threshold: Int = lowThreshold,
    ): List<LowItem> {
        val resetAt = (threshold + 5).coerceAtMost(95)
        val model = PodModels.byId(state.modelId) ?: PodModels.inferFromName(state.modelName)
        val candidates = if (model?.isSingleHeadset == true) {
            val single = if (state.left.percent != null || state.left.charging) state.left else state.right
            listOf("Headphones" to single)
        } else {
            listOf(
                "Left AirPod" to state.left,
                "Right AirPod" to state.right,
                "Charging case" to state.caseBattery,
            )
        }
        val triggered = mutableListOf<LowItem>()
        for ((label, battery) in candidates) {
            val pct = battery.percent ?: continue
            if (battery.charging || pct >= resetAt) {
                lastLowAt.remove(label)
                continue
            }
            if (pct <= threshold) {
                val prev = lastLowAt[label]
                if (prev == null || nowMs - prev >= lowCooldownMs) {
                    lastLowAt[label] = nowMs
                    triggered += LowItem(label, pct)
                }
            }
        }
        return triggered
    }

    fun evaluateCaseFull(state: PodState): Boolean {
        val pct = state.caseBattery.percent
        val chg = state.caseBattery.charging
        if (!chg || (pct != null && pct < 98)) {
            caseFullNotified = false
            return false
        }
        if (chg && pct == 100 && !caseFullNotified) {
            caseFullNotified = true
            return true
        }
        return false
    }
}
