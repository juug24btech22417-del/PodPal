package com.podpal.data

import android.content.Context
import android.content.SharedPreferences
import com.podpal.core.PodState

/**
 * Rolling 24-hour log of battery readings, used by the drain timeline.
 *
 * Samples are the real values decoded from the AirPods advertisements, kept in a compact
 * string so a day of readings costs a few kilobytes. Nothing here estimates or interpolates:
 * a missing battery simply stays missing.
 */
class BatteryHistory(context: Context) {

    private val appContext = context.applicationContext

    private val baseSp: SharedPreferences =
        appContext.getSharedPreferences("podpal", Context.MODE_PRIVATE)

    private fun currentScope(): String =
        deviceScopePrefix(Prefs(appContext).dataDeviceAddress())

    /** The graph is stored per connected pair, so switching pairs loads that pair's graph. */
    private val sp: SharedPreferences
        get() {
            val prefix = currentScope()
            if (prefix.isEmpty()) return baseSp
            if (baseSp.contains(KEY_HISTORY)) migrateLegacyKeys(baseSp, prefix, listOf(KEY_HISTORY))
            return ScopedPrefs(baseSp, prefix)
        }

    private var cache: List<Sample>? = null
    private var cacheScope: String? = null
    private var cacheAt = 0L

    data class Sample(
        val time: Long,
        val left: Int?,
        val right: Int?,
        val case: Int?,
    )

    fun record(state: PodState) {
        add(state.updatedAt, state.left.percent, state.right.percent, state.caseBattery.percent)
    }

    /** Adds the last known reading (with its real timestamp) when the log is still empty. */
    fun seedLastKnown(prefs: Prefs) {
        if (read().isNotEmpty()) return
        val seen = prefs.lastSeen()
        if (seen <= 0L) return
        add(
            seen,
            prefs.lastLeft().takeIf { it >= 0 },
            prefs.lastRight().takeIf { it >= 0 },
            prefs.lastCase().takeIf { it >= 0 },
        )
    }

    /** Samples inside the last 24 hours, oldest first. */
    fun recent(now: Long = System.currentTimeMillis()): List<Sample> {
        val scope = currentScope()
        val cached = cache
        if (cached != null && cacheScope == scope && now - cacheAt < CACHE_MS) return cached
        val fresh = read().filter { it.time >= now - RETENTION_MS && it.time <= now + MINUTE_MS }
        cache = fresh
        cacheScope = scope
        cacheAt = now
        return fresh
    }

    private fun add(time: Long, left: Int?, right: Int?, case: Int?) {
        if (left == null && right == null && case == null) return

        val samples = read().toMutableList()
        val last = samples.lastOrNull()
        val since = if (last == null) Long.MAX_VALUE else time - last.time
        if (since < MIN_INTERVAL_MS) return

        val changed = last == null || last.left != left || last.right != right || last.case != case
        if (!changed && since < HEARTBEAT_MS) return

        samples += Sample(time, left, right, case)
        val pruned = samples
            .filter { it.time >= time - RETENTION_MS }
            .takeLast(MAX_SAMPLES)
        write(pruned)
    }

    private fun read(): List<Sample> {
        val raw = sp.getString(KEY_HISTORY, null) ?: return emptyList()
        if (raw.isEmpty()) return emptyList()
        return raw.split(';').mapNotNull { entry ->
            val parts = entry.split(',')
            if (parts.size != 4) return@mapNotNull null
            val time = parts[0].toLongOrNull() ?: return@mapNotNull null
            Sample(
                time = time,
                left = parts[1].toIntOrNull()?.takeIf { it >= 0 },
                right = parts[2].toIntOrNull()?.takeIf { it >= 0 },
                case = parts[3].toIntOrNull()?.takeIf { it >= 0 },
            )
        }
    }

    private fun write(samples: List<Sample>) {
        val encoded = samples.joinToString(";") { sample ->
            "${sample.time},${sample.left ?: -1},${sample.right ?: -1},${sample.case ?: -1}"
        }
        sp.edit().putString(KEY_HISTORY, encoded).apply()
        cache = samples
        cacheScope = currentScope()
        cacheAt = System.currentTimeMillis()
    }

    companion object {
        const val RETENTION_MS = 26 * 60 * 60 * 1000L
        const val WINDOW_MS = 24 * 60 * 60 * 1000L
        private const val MINUTE_MS = 60 * 1000L
        private const val MIN_INTERVAL_MS = 2 * MINUTE_MS
        private const val HEARTBEAT_MS = 5 * MINUTE_MS
        private const val CACHE_MS = 5_000L
        private const val MAX_SAMPLES = 900
        private const val KEY_HISTORY = "battery_history"
    }
}
