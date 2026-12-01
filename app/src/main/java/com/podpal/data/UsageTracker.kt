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
            kotlin.math.abs(last.left - l) >= 2 ||
                kotlin.math.abs(last.right - r) >= 2 ||
                kotlin.math.abs(last.casePct - c) >= 2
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
    fun buildInsights(): List<String> {
        val samples = batterySamples()
        val insights = mutableListOf<String>()

        val playMins = playbackMsToday() / 60_000L
        val interrupts = interruptionsToday()
        insights += when {
            playMins >= 60 -> "Listened for ${playMins / 60}h ${playMins % 60}m today with $interrupts interruption(s)."
            playMins > 0 -> "Listened for ${playMins}m today with $interrupts interruption(s)."
            else -> "No active playback recorded yet today."
        }

        if (samples.size >= 2) {
            val chargingSamples = samples.filter { it.leftCharging || it.rightCharging || it.caseCharging }
            if (chargingSamples.size >= 2) {
                val first = chargingSamples.first()
                val last = chargingSamples.last()
                val hrs = (last.timeMs - first.timeMs) / 3_600_000.0
                if (hrs > 0.05) {
                    val gain = ((last.left - first.left).coerceAtLeast(0) + (last.right - first.right).coerceAtLeast(0)) / 2.0
                    if (gain >= 2.0) {
                        val rate = (gain / hrs).toInt().coerceAtMost(200)
                        insights += "Charging speed averaging ~$rate% per hour during recent top-ups."
                    } else {
                        insights += "Charging detected — buds are topped up or maintaining charge."
                    }
                }
            }

            val latest = samples.last()
            if (latest.left >= 0 && latest.right >= 0) {
                val diff = kotlin.math.abs(latest.left - latest.right)
                insights += when {
                    diff <= 3 -> "Left & Right buds are discharging evenly (${latest.left}% vs ${latest.right}%)."
                    latest.left < latest.right -> "Left bud is ${diff}% lower than Right — likely carrying primary mic duties."
                    else -> "Right bud is ${diff}% lower than Left — likely carrying primary mic duties."
                }
            }
        } else {
            insights += "Keep AirPods connected for a few minutes to populate live charging & drain trends."
        }

        return insights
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
        private const val SAMPLE_INTERVAL_MS = 3 * 60_000L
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
