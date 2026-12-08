package com.podpal.core

/**
 * Tracks battery drain over time and estimates hours / minutes remaining.
 *
 * Uses live least-squares drain rate once [MIN_SAMPLES] real drops are observed,
 * and falls back to the rated AirPods Pro discharge curve until then so an
 * estimate is available immediately when enabled.
 */
class SmartBatteryEstimator(
    private val tag: String = "bud",
    private val baselineMinutes: Long = BUD_BASELINE_MINUTES,
) {

    data class Sample(val timeMs: Long, val percent: Int)

    private val samples = ArrayDeque<Sample>(WINDOW + 1)

    fun record(percent: Int, nowMs: Long = System.currentTimeMillis()) {
        val last = samples.lastOrNull()
        if (last != null) {
            if (nowMs - last.timeMs > MAX_GAP_MS) {
                samples.clear()
            } else {
                if (last.percent == percent) return
                if (percent > last.percent + 1) samples.clear()
            }
        }
        samples.addLast(Sample(nowMs, percent))
        while (samples.size > WINDOW) samples.removeFirst()
    }

    /** Returns a human-readable estimate like "~3h 36m left" or null if 0%. */
    fun estimate(currentPercent: Int): String? {
        if (currentPercent <= 0) return null

        if (samples.size >= MIN_SAMPLES) {
            val n = samples.size.toDouble()
            val sumX = samples.sumOf { it.timeMs.toDouble() }
            val sumY = samples.sumOf { it.percent.toDouble() }
            val sumXY = samples.sumOf { it.timeMs.toDouble() * it.percent.toDouble() }
            val sumX2 = samples.sumOf { it.timeMs.toDouble() * it.timeMs.toDouble() }

            val denom = n * sumX2 - sumX * sumX
            if (denom != 0.0) {
                val slope = (n * sumXY - sumX * sumY) / denom
                if (slope < 0) {
                    val msRemaining = (currentPercent / -slope).toLong()
                    formatMinutes(msRemaining / 60_000)?.let { return it }
                }
            }
        }

        // Immediate baseline estimate while collecting enough live drain samples
        val estMinutes = (currentPercent * baselineMinutes) / 100L
        return formatMinutes(estMinutes)
    }

    fun reset() = samples.clear()

    companion object {
        private const val WINDOW = 20
        private const val MIN_SAMPLES = 3
        private const val MAX_GAP_MS = 15 * 60_000L
        private const val MAX_ESTIMATE_MINUTES = 48 * 60L
        const val BUD_BASELINE_MINUTES = 270L   // ~4.5h rated listening time
        const val CASE_BASELINE_MINUTES = 1440L // ~24h rated case reserve

        fun baselineEstimate(percent: Int, isCase: Boolean = false): String? {
            if (percent <= 0) return null
            val base = if (isCase) CASE_BASELINE_MINUTES else BUD_BASELINE_MINUTES
            return formatMinutes((percent * base) / 100L)
        }

        private fun formatMinutes(totalMinutes: Long): String? {
            if (totalMinutes < 2 || totalMinutes > MAX_ESTIMATE_MINUTES) return null
            val hours = totalMinutes / 60
            val mins = totalMinutes % 60
            return when {
                hours > 0 && mins > 0 -> "~${hours}h ${mins}m left"
                hours > 0 -> "~${hours}h left"
                else -> "~${mins}m left"
            }
        }
    }
}
