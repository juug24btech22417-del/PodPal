package com.podpal.core

/**
 * Tracks battery drain over time and estimates hours / minutes remaining.
 *
 * Strategy:
 *  - Keep a short circular buffer of (timestamp, percent) samples.
 *  - Compute a least-squares drain rate (% per ms).
 *  - Multiply current percent by (1 / rate) to get ms remaining → format nicely.
 *  - Return null if we have fewer than MIN_SAMPLES or the rate is non-positive
 *    (charging, constant, or insufficient data).
 */
class SmartBatteryEstimator(private val tag: String = "bud") {

    data class Sample(val timeMs: Long, val percent: Int)

    private val samples = ArrayDeque<Sample>(WINDOW + 1)

    fun record(percent: Int, nowMs: Long = System.currentTimeMillis()) {
        val last = samples.lastOrNull()
        if (last != null) {
            if (last.percent == percent) return
            // If percentage jumped up while not marked charging, reset the window.
            if (percent > last.percent + 1) samples.clear()
        }
        samples.addLast(Sample(nowMs, percent))
        while (samples.size > WINDOW) samples.removeFirst()
    }

    /** Returns a human-readable estimate like "~4h 20m left" or null if unknown. */
    fun estimate(currentPercent: Int): String? {
        if (samples.size < MIN_SAMPLES) return null
        if (currentPercent <= 0) return null

        // Least-squares slope: Δ%/Δms (negative = draining)
        val n = samples.size.toDouble()
        val sumX = samples.sumOf { it.timeMs.toDouble() }
        val sumY = samples.sumOf { it.percent.toDouble() }
        val sumXY = samples.sumOf { it.timeMs.toDouble() * it.percent.toDouble() }
        val sumX2 = samples.sumOf { it.timeMs.toDouble() * it.timeMs.toDouble() }

        val denom = n * sumX2 - sumX * sumX
        if (denom == 0.0) return null

        val slope = (n * sumXY - sumX * sumY) / denom // % per ms
        if (slope >= 0) return null // not draining

        val drainRatePerMs = -slope
        val msRemaining = (currentPercent / drainRatePerMs).toLong()
        return formatDuration(msRemaining)
    }

    private fun formatDuration(ms: Long): String? {
        val totalMinutes = ms / 60_000
        if (totalMinutes < 5 || totalMinutes > MAX_ESTIMATE_MINUTES) return null
        val hours = totalMinutes / 60
        val mins = totalMinutes % 60
        return if (hours > 0) "~${hours}h ${mins}m left" else "~${mins}m left"
    }

    fun reset() = samples.clear()

    companion object {
        private const val WINDOW = 20
        private const val MIN_SAMPLES = 3
        private const val MAX_ESTIMATE_MINUTES = 48 * 60L
    }
}
