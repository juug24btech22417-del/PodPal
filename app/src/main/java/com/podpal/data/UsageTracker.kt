package com.podpal.data

import android.content.Context
import com.podpal.core.PodState
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Persists daily playback time, interruptions, connection history,
 * and 24-hour battery/charging samples for the Insights & Charging Graph screen.
 */
class UsageTracker(context: Context) {

    data class HistoryEvent(
        val timeMs: Long,
        val type: String,
        val detail: String,
    )

    data class BatterySample(
        val timeMs: Long,
        val left: Int,
        val right: Int,
        val casePct: Int,
        val leftCharging: Boolean,
        val rightCharging: Boolean,
        val caseCharging: Boolean,
    )

    private val sp = context.applicationContext
        .getSharedPreferences("podpal_usage", Context.MODE_PRIVATE)

    private fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun ensureToday() {
        val today = todayKey()
        if (sp.getString(KEY_DATE, null) != today) {
            sp.edit()
                .putString(KEY_DATE, today)
                .putLong(KEY_PLAYBACK_MS, 0L)
                .putInt(KEY_INTERRUPTIONS, 0)
                .putInt(KEY_CONNECTIONS, 0)
                .apply()
        }
    }

    fun playbackMsToday(): Long {
        ensureToday()
        return sp.getLong(KEY_PLAYBACK_MS, 0L)
    }

    fun interruptionsToday(): Int {
        ensureToday()
        return sp.getInt(KEY_INTERRUPTIONS, 0)
    }

    fun connectionsToday(): Int {
        ensureToday()
        return sp.getInt(KEY_CONNECTIONS, 0)
    }

    fun addPlaybackMs(deltaMs: Long) = synchronized(lock) {
        if (deltaMs <= 0 || deltaMs > 120_000L) return
        ensureToday()
        val updated = sp.getLong(KEY_PLAYBACK_MS, 0L) + deltaMs
        sp.edit().putLong(KEY_PLAYBACK_MS, updated).apply()
    }

    fun recordConnection(connected: Boolean, detail: String) = synchronized(lock) {
        ensureToday()
        if (connected) {
            val count = sp.getInt(KEY_CONNECTIONS, 0) + 1
            sp.edit().putInt(KEY_CONNECTIONS, count).apply()
        }
        addEvent(if (connected) "Connected" else "Disconnected", detail)
    }

    fun recordInterruption(detail: String) = synchronized(lock) {
        ensureToday()
        val count = sp.getInt(KEY_INTERRUPTIONS, 0) + 1
        sp.edit().putInt(KEY_INTERRUPTIONS, count).apply()
        addEvent("Interruption", detail)
    }

    fun recordQuickSwitch(detail: String) = synchronized(lock) {
        addEvent("Audio Switched", detail)
    }

    fun recordChargingChange(detail: String) = synchronized(lock) {
        addEvent("Charging", detail)
    }

    private fun addEvent(type: String, detail: String) {
        val now = System.currentTimeMillis()
        val list = events().toMutableList()
        // Deduplicate rapid identical events within 5 seconds
        val last = list.firstOrNull()
        if (last != null && last.type == type && (now - last.timeMs) < 5_000L) return

        list.add(0, HistoryEvent(now, type, detail))
        val trimmed = list.take(MAX_EVENTS)
        val arr = JSONArray()
        for (e in trimmed) {
            arr.put(
                JSONObject()
                    .put("t", e.timeMs)
                    .put("type", e.type)
                    .put("detail", e.detail),
            )
        }
        sp.edit().putString(KEY_EVENTS, arr.toString()).apply()
    }

    fun events(): List<HistoryEvent> {
        val raw = sp.getString(KEY_EVENTS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(HistoryEvent(o.getLong("t"), o.getString("type"), o.getString("detail")))
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun recordBatterySample(state: PodState) = synchronized(lock) {
        val now = state.updatedAt
        val l = state.left.percent ?: -1
        val r = state.right.percent ?: -1
        val c = state.caseBattery.percent ?: -1
        if (l < 0 && r < 0 && c < 0) return

        val list = batterySamples().toMutableList()
        val last = list.lastOrNull()
        val chargingChanged = last != null && (
            last.leftCharging != state.left.charging ||
                last.rightCharging != state.right.charging ||
                last.caseCharging != state.caseBattery.charging
            )
        val levelChanged = last != null && (
            kotlin.math.abs(last.left - l) >= 1 ||
                kotlin.math.abs(last.right - r) >= 1 ||
                kotlin.math.abs(last.casePct - c) >= 1
            )
        val elapsed = if (last == null) Long.MAX_VALUE else now - last.timeMs
        if (last != null && !chargingChanged && !levelChanged && elapsed < SAMPLE_INTERVAL_MS) return

        list.add(
            BatterySample(
                timeMs = now,
                left = l,
                right = r,
                casePct = c,
                leftCharging = state.left.charging,
                rightCharging = state.right.charging,
                caseCharging = state.caseBattery.charging,
            ),
        )
        val cutoff = now - WINDOW_MS
        val trimmed = list.filter { it.timeMs >= cutoff }.takeLast(MAX_SAMPLES)
        val arr = JSONArray()
        for (s in trimmed) {
            arr.put(
                JSONObject()
                    .put("t", s.timeMs)
                    .put("l", s.left)
                    .put("r", s.right)
                    .put("c", s.casePct)
                    .put("lc", s.leftCharging)
                    .put("rc", s.rightCharging)
                    .put("cc", s.caseCharging),
            )
        }
        sp.edit().putString(KEY_SAMPLES, arr.toString()).apply()
    }

    fun batterySamples(): List<BatterySample> {
        val raw = sp.getString(KEY_SAMPLES, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        BatterySample(
                            timeMs = o.getLong("t"),
                            left = o.getInt("l"),
                            right = o.getInt("r"),
                            casePct = o.getInt("c"),
                            leftCharging = o.optBoolean("lc", false),
                            rightCharging = o.optBoolean("rc", false),
                            caseCharging = o.optBoolean("cc", false),
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Generates human-readable insights from the recorded charging & battery samples. */
    fun buildInsights(context: Context? = null): List<String> {
        val samples = batterySamples()
        val insights = mutableListOf<String>()

        val playMs = playbackMsToday()
        val interrupts = interruptionsToday()
        val conns = connectionsToday()
        insights += when {
            playMs >= 60_000L -> "Playback: ${formatDuration(playMs)} today · $interrupts interruption(s) · $conns connection(s)."
            else -> "Session ready · $conns connection(s) and $interrupts interruption(s) logged today."
        }

        val latestChargingSession = latestContiguousSession(samples) { it.leftCharging || it.rightCharging || it.caseCharging }
        if (latestChargingSession.size >= 2) {
            val first = latestChargingSession.first()
            val last = latestChargingSession.last()
            val hrs = (last.timeMs - first.timeMs) / 3_600_000.0
            if (hrs >= 0.02) {
                val gain = averageChargeGain(first, last)
                if (gain >= 1.0) {
                    val rate = kotlin.math.round(gain / hrs).toInt().coerceIn(5, 250)
                    insights += "Charging speed averaging ~$rate%/hr during recent top-up."
                } else {
                    insights += "Charging active — buds/case are topped up or maintaining full charge."
                }
            }
        }

        // Live drain rate across the latest contiguous discharging session (ignores idle/charging gaps)
        val drainSession = latestContiguousDrainSession(samples)
        val drainInsight = computeDrainInsight(drainSession, currentlyCharging = samples.lastOrNull()?.let { it.leftCharging && it.rightCharging } == true)
        if (drainInsight != null) {
            insights += drainInsight
        } else if (samples.isNotEmpty()) {
            insights += "Live drain rate: measuring… (needs a few minutes of active listening)."
        }

        val latest = samples.lastOrNull()
        val lPct = latest?.left?.takeIf { it >= 0 } ?: context?.let { Prefs(it).lastLeft().takeIf { p -> p >= 0 } }
        val rPct = latest?.right?.takeIf { it >= 0 } ?: context?.let { Prefs(it).lastRight().takeIf { p -> p >= 0 } }
        val cPct = latest?.casePct?.takeIf { it >= 0 } ?: context?.let { Prefs(it).lastCase().takeIf { p -> p >= 0 } }

        if (lPct != null && rPct != null) {
            val diff = kotlin.math.abs(lPct - rPct)
            insights += when {
                diff <= 3 -> "Left & Right buds are balanced ($lPct% vs $rPct%)."
                lPct < rPct -> "Left bud is ${diff}% lower than Right ($lPct% vs $rPct%) — carrying primary mic."
                else -> "Right bud is ${diff}% lower than Left ($rPct% vs $lPct%) — carrying primary mic."
            }
        }

        if (cPct != null) {
            val topUps = (cPct / 25.0).let { String.format(Locale.US, "%.1f", it) }
            insights += "Case at $cPct% — roughly $topUps full earbud recharges remaining."
        }

        return insights
    }

    private fun averageChargeGain(first: BatterySample, last: BatterySample): Double {
        val deltas = mutableListOf<Double>()
        if (first.left >= 0 && last.left >= 0 && last.left > first.left) {
            deltas += (last.left - first.left).toDouble()
        }
        if (first.right >= 0 && last.right >= 0 && last.right > first.right) {
            deltas += (last.right - first.right).toDouble()
        }
        if (deltas.isEmpty() && first.casePct >= 0 && last.casePct >= 0 && last.casePct > first.casePct) {
            deltas += (last.casePct - first.casePct).toDouble()
        }
        return if (deltas.isEmpty()) 0.0 else deltas.average()
    }

    private fun latestContiguousSession(
        samples: List<BatterySample>,
        predicate: (BatterySample) -> Boolean,
    ): List<BatterySample> {
        val endIdx = samples.indexOfLast(predicate)
        if (endIdx < 0) return emptyList()
        val session = ArrayList<BatterySample>()
        var nextTime = samples[endIdx].timeMs
        for (i in endIdx downTo 0) {
            val s = samples[i]
            if (!predicate(s)) break
            if (nextTime - s.timeMs > SESSION_GAP_MS) break
            session.add(s)
            nextTime = s.timeMs
        }
        session.reverse()
        return session
    }

    private fun isDischargingSample(s: BatterySample): Boolean =
        (!s.leftCharging && s.left >= 0) || (!s.rightCharging && s.right >= 0)

    private fun activeLevel(s: BatterySample): Double? {
        val vals = mutableListOf<Int>()
        if (!s.leftCharging && s.left >= 0) vals += s.left
        if (!s.rightCharging && s.right >= 0) vals += s.right
        return if (vals.isEmpty()) null else vals.average()
    }

    private fun latestContiguousDrainSession(samples: List<BatterySample>): List<BatterySample> {
        var idx = samples.indexOfLast(::isDischargingSample)
        while (idx >= 0) {
            val session = ArrayList<BatterySample>()
            var nextTime = samples[idx].timeMs
            var nextLevel = activeLevel(samples[idx]) ?: break
            var i = idx
            while (i >= 0) {
                val s = samples[i]
                if (!isDischargingSample(s)) break
                if (nextTime - s.timeMs > SESSION_GAP_MS) break
                val lvl = activeLevel(s) ?: break
                // Battery jumping down while walking backwards means a recharge happened in between.
                if (nextLevel - lvl > 2.0) break
                session.add(s)
                nextTime = s.timeMs
                nextLevel = lvl
                i--
            }
            session.reverse()
            if (session.size >= 2) {
                val hrs = (session.last().timeMs - session.first().timeMs) / 3_600_000.0
                val drop = (activeLevel(session.first()) ?: 0.0) - (activeLevel(session.last()) ?: 0.0)
                if (hrs >= 0.05 && drop >= 1.0) return session
            }
            idx = i - 1
            while (idx >= 0 && !isDischargingSample(samples[idx])) idx--
        }
        return emptyList()
    }

    private fun linearDrainPerHour(points: List<Pair<Long, Double>>): Double? {
        if (points.size < 2) return null
        val t0 = points.first().first
        val n = points.size.toDouble()
        var sumX = 0.0
        var sumY = 0.0
        var sumXY = 0.0
        var sumX2 = 0.0
        for ((t, y) in points) {
            val hrs = (t - t0) / 3_600_000.0
            sumX += hrs
            sumY += y
            sumXY += hrs * y
            sumX2 += hrs * hrs
        }
        val denom = n * sumX2 - sumX * sumX
        if (denom <= 0.0) return null
        val slope = (n * sumXY - sumX * sumY) / denom
        return if (slope < -0.5) (-slope).coerceIn(1.0, 60.0) else null
    }

    private fun computeDrainInsight(session: List<BatterySample>, currentlyCharging: Boolean): String? {
        if (session.size < 2) return null
        val hrs = (session.last().timeMs - session.first().timeMs) / 3_600_000.0
        if (hrs < 0.05) return null

        val avgPoints = session.mapNotNull { s -> activeLevel(s)?.let { s.timeMs to it } }
        val avgRate = linearDrainPerHour(avgPoints) ?: return null
        val rounded = kotlin.math.round(avgRate).toInt().coerceIn(1, 60)

        val leftPts = session.mapNotNull { s ->
            if (!s.leftCharging && s.left >= 0) s.timeMs to s.left.toDouble() else null
        }
        val rightPts = session.mapNotNull { s ->
            if (!s.rightCharging && s.right >= 0) s.timeMs to s.right.toDouble() else null
        }
        val lRate = linearDrainPerHour(leftPts)?.let { kotlin.math.round(it).toInt().coerceIn(1, 60) }
        val rRate = linearDrainPerHour(rightPts)?.let { kotlin.math.round(it).toInt().coerceIn(1, 60) }

        val prefix = if (currentlyCharging) "Last session drain" else "Live drain rate"
        val breakdown = if (lRate != null && rRate != null && kotlin.math.abs(lRate - rRate) >= 1) {
            " (L ~$lRate%/hr · R ~$rRate%/hr)"
        } else {
            ""
        }
        return "$prefix: ~$rounded%/hr while listening$breakdown."
    }

    companion object {
        private val lock = Any()
        private const val KEY_DATE = "usage_date"
        private const val KEY_PLAYBACK_MS = "playback_ms"
        private const val KEY_INTERRUPTIONS = "interruptions"
        private const val KEY_CONNECTIONS = "connections"
        private const val KEY_EVENTS = "history_events"
        private const val KEY_SAMPLES = "battery_samples"
        private const val MAX_EVENTS = 30
        private const val MAX_SAMPLES = 120
        private const val SAMPLE_INTERVAL_MS = 60_000L
        private const val SESSION_GAP_MS = 15 * 60_000L
        private const val WINDOW_MS = 24 * 60 * 60_000L

        fun formatDuration(ms: Long): String {
            val totalMins = ms / 60_000L
            val h = totalMins / 60
            val m = totalMins % 60
            return when {
                h > 0 -> "${h}h ${m}m"
                m > 0 -> "${m}m"
                else -> "0m"
            }
        }
    }
}
