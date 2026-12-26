package com.podpal.data

import android.content.Context
import android.content.SharedPreferences
import com.podpal.core.PodState
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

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

    private val appContext = context.applicationContext

    private val baseSp: SharedPreferences =
        appContext.getSharedPreferences("podpal_usage", Context.MODE_PRIVATE)

    /** Keys resolve under the currently connected pair, so each pair has its own data. */
    private val sp: SharedPreferences
        get() {
            val prefix = deviceScopePrefix(Prefs(appContext).dataDeviceAddress())
            if (prefix.isEmpty()) return baseSp
            if (LEGACY_KEYS.any { baseSp.contains(it) }) migrateLegacyKeys(baseSp, prefix, LEGACY_KEYS)
            return ScopedPrefs(baseSp, prefix)
        }

    private fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun ensureToday() {
        val today = todayKey()
        val stored = sp.getString(KEY_DATE, null)
        if (stored == today) return
        // Keep yesterday's counters before they are reset, so the 10-day
        // health card has a real history to read.
        if (stored != null) archiveDay(stored)
        sp.edit()
            .putString(KEY_DATE, today)
            .putLong(KEY_PLAYBACK_MS, 0L)
            .putInt(KEY_INTERRUPTIONS, 0)
            .putInt(KEY_CONNECTIONS, 0)
            .putInt(KEY_CHARGES, 0)
            .putInt(KEY_DEEP_DROPS, 0)
            .putLong(KEY_LONGEST_SESSION, 0L)
            .putLong(KEY_CURRENT_SESSION, 0L)
            .putLong(KEY_LAST_TICK, 0L)
            .remove(KEY_LAST_DEEP_DROP)
            .apply()
    }

    /** Moves the finished day into the short rolling daily history. */
    private fun archiveDay(date: String) {
        val entry = DailyStat(
            date = date,
            playbackMs = sp.getLong(KEY_PLAYBACK_MS, 0L),
            interruptions = sp.getInt(KEY_INTERRUPTIONS, 0),
            connections = sp.getInt(KEY_CONNECTIONS, 0),
            chargeSessions = sp.getInt(KEY_CHARGES, 0),
            deepDrops = sp.getInt(KEY_DEEP_DROPS, 0),
            longestSessionMs = maxOf(
                sp.getLong(KEY_LONGEST_SESSION, 0L),
                sp.getLong(KEY_CURRENT_SESSION, 0L),
            ),
        )
        val list = dailyStats().filter { it.date != date }.toMutableList()
        list.add(entry)
        writeDaily(list)
    }

    private fun writeDaily(list: List<DailyStat>) {
        val cutoff = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            .format(Date(System.currentTimeMillis() - HISTORY_DAYS * DAY_MS))
        val trimmed = list
            .filter { it.date >= cutoff }
            .sortedBy { it.date }
            .takeLast(HISTORY_DAYS)
        val arr = JSONArray()
        for (d in trimmed) {
            arr.put(
                JSONObject()
                    .put("d", d.date)
                    .put("p", d.playbackMs)
                    .put("i", d.interruptions)
                    .put("c", d.connections)
                    .put("g", d.chargeSessions)
                    .put("x", d.deepDrops)
                    .put("s", d.longestSessionMs),
            )
        }
        sp.edit().putString(KEY_DAILY, arr.toString()).apply()
    }

    /** Finished days only (today is still live and read from its own counters). */
    fun dailyStats(): List<DailyStat> {
        val raw = sp.getString(KEY_DAILY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        DailyStat(
                            date = o.getString("d"),
                            playbackMs = o.optLong("p", 0L),
                            interruptions = o.optInt("i", 0),
                            connections = o.optInt("c", 0),
                            chargeSessions = o.optInt("g", 0),
                            deepDrops = o.optInt("x", 0),
                            longestSessionMs = o.optLong("s", 0L),
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Counts one "deep drop" (a bud taken below 20%) at most once every
     * [DEEP_DROP_COOLDOWN_MS], so walking around at 18% is not counted again
     * and again.
     */
    fun recordDeepDrop(percent: Int) = synchronized(lock) {
        if (percent < 0 || percent >= DEEP_DROP_LEVEL) return
        ensureToday()
        val now = System.currentTimeMillis()
        if (now - sp.getLong(KEY_LAST_DEEP_DROP, 0L) < DEEP_DROP_COOLDOWN_MS) return
        sp.edit()
            .putLong(KEY_LAST_DEEP_DROP, now)
            .putInt(KEY_DEEP_DROPS, sp.getInt(KEY_DEEP_DROPS, 0) + 1)
            .apply()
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
        val now = System.currentTimeMillis()
        val updated = sp.getLong(KEY_PLAYBACK_MS, 0L) + deltaMs
        val lastTick = sp.getLong(KEY_LAST_TICK, 0L)
        val continuous = lastTick > 0L && now - lastTick <= deltaMs + 60_000L
        val sessionMs = if (continuous) sp.getLong(KEY_CURRENT_SESSION, 0L) + deltaMs else deltaMs
        val editor = sp.edit()
            .putLong(KEY_PLAYBACK_MS, updated)
            .putLong(KEY_CURRENT_SESSION, sessionMs)
            .putLong(KEY_LAST_TICK, now)
        if (sessionMs > sp.getLong(KEY_LONGEST_SESSION, 0L)) {
            editor.putLong(KEY_LONGEST_SESSION, sessionMs)
        }
        editor.apply()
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
        ensureToday()
        sp.edit().putInt(KEY_CHARGES, sp.getInt(KEY_CHARGES, 0) + 1).apply()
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
        val lRate = linearDrainPerHour(leftPts)
        val rRate = linearDrainPerHour(rightPts)
        if (lRate != null && rRate != null) {
            recordDrainSession(session.last().timeMs, lRate, rRate)
        }
        val lRounded = lRate?.let { kotlin.math.round(it).toInt().coerceIn(1, 60) }
        val rRounded = rRate?.let { kotlin.math.round(it).toInt().coerceIn(1, 60) }

        val prefix = if (currentlyCharging) "Last session drain" else "Live drain rate"
        val breakdown = if (lRounded != null && rRounded != null && kotlin.math.abs(lRounded - rRounded) >= 1) {
            " (L ~$lRounded%/hr · R ~$rRounded%/hr)"
        } else {
            ""
        }
        return "$prefix: ~$rounded%/hr while listening$breakdown."
    }

    private fun recordDrainSession(timeMs: Long, leftRate: Double, rightRate: Double) = synchronized(lock) {
        val list = drainHistory().toMutableList()
        val last = list.lastOrNull()
        if (last != null && kotlin.math.abs(timeMs - last.timeMs) < 10 * 60_000L) {
            list[list.lastIndex] = DrainSession(timeMs, leftRate, rightRate)
        } else {
            list.add(DrainSession(timeMs, leftRate, rightRate))
        }
        val cutoff = System.currentTimeMillis() - DRIFT_WINDOW_MS
        val trimmed = list.filter { it.timeMs >= cutoff }.takeLast(MAX_DRIFT_SESSIONS)
        val arr = JSONArray()
        for (d in trimmed) {
            arr.put(
                JSONObject()
                    .put("t", d.timeMs)
                    .put("l", d.leftRate)
                    .put("r", d.rightRate),
            )
        }
        sp.edit().putString(KEY_DRIFT_HISTORY, arr.toString()).apply()
    }

    fun drainHistory(): List<DrainSession> {
        val raw = sp.getString(KEY_DRIFT_HISTORY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(DrainSession(o.getLong("t"), o.getDouble("l"), o.getDouble("r")))
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun batteryHealthDrift(): BatteryDriftSummary {
        val history = drainHistory()
        if (history.isEmpty()) {
            return BatteryDriftSummary(
                sessionCount = 0,
                daysTracked = 0,
                avgLeftRate = null,
                avgRightRate = null,
                driftPercent = 0,
                status = "Collecting",
                summary = "Listen with both buds for a few sessions to measure long-term Left vs. Right cell wear.",
            )
        }
        val avgL = history.map { it.leftRate }.average()
        val avgR = history.map { it.rightRate }.average()
        val maxRate = maxOf(avgL, avgR).coerceAtLeast(0.1)
        val driftPct = kotlin.math.round((kotlin.math.abs(avgL - avgR) / maxRate) * 100.0).toInt()
        val dayMs = 24 * 60 * 60_000L
        val days = history.map { it.timeMs / dayMs }.distinct().size
        val (status, summary) = when {
            driftPct <= 10 -> "Healthy" to "Left (~${kotlin.math.round(avgL).toInt()}%/hr) and Right (~${kotlin.math.round(avgR).toInt()}%/hr) are aging evenly across $days day(s)."
            driftPct <= 22 -> {
                val faster = if (avgL > avgR) "Left" else "Right"
                "Mild Drift" to "$faster bud drains ~$driftPct% faster over $days day(s) — often due to primary mic usage."
            }
            else -> {
                val faster = if (avgL > avgR) "Left" else "Right"
                "Uneven Wear" to "$faster bud drains ~$driftPct% faster across ${history.size} sessions, indicating uneven battery wear."
            }
        }
        return BatteryDriftSummary(
            sessionCount = history.size,
            daysTracked = days,
            avgLeftRate = avgL,
            avgRightRate = avgR,
            driftPercent = driftPct,
            status = status,
            summary = summary,
        )
    }

    /**
     * Builds the 10-day health card: a score, a grade, plain-language advice,
     * and one bar per day of listening time.
     *
     * The score has three parts and only the parts that have data are used:
     * charge care (40), bud balance (30) and daily use (30).
     */
    fun podHealth(): PodHealth {
        ensureToday()

        val archived = dailyStats().associateBy { it.date }
        val today = DailyStat(
            date = todayKey(),
            playbackMs = playbackMsToday(),
            interruptions = interruptionsToday(),
            connections = connectionsToday(),
            chargeSessions = sp.getInt(KEY_CHARGES, 0),
            deepDrops = sp.getInt(KEY_DEEP_DROPS, 0),
        )

        val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val labelFmt = SimpleDateFormat("d", Locale.US)
        val cal = java.util.Calendar.getInstance()
        val bars = ArrayList<HealthBar>(HEALTH_DAYS)
        val windowDays = ArrayList<DailyStat>(HEALTH_DAYS)
        for (back in HEALTH_DAYS - 1 downTo 0) {
            cal.time = Date()
            cal.add(java.util.Calendar.DAY_OF_YEAR, -back)
            val key = dayFmt.format(cal.time)
            val stat = if (key == today.date) today else archived[key]
                ?: DailyStat(key, 0L, 0, 0, 0, 0)
            windowDays.add(stat)
            val fullDateFmt = SimpleDateFormat("EEE, MMM d", Locale.US)
            val fullDate = fullDateFmt.format(cal.time)
            bars.add(
                HealthBar(
                    label = labelFmt.format(cal.time),
                    ms = stat.playbackMs,
                    isToday = back == 0,
                    dateText = fullDate,
                    drops = stat.deepDrops,
                    charges = stat.chargeSessions,
                ),
            )
        }

        val totalMs = windowDays.sumOf { it.playbackMs }
        val activeDays = windowDays.count { it.playbackMs >= ACTIVE_DAY_MS }
        val deepDrops = windowDays.sumOf { it.deepDrops }
        val chargeSessions = windowDays.sumOf { it.chargeSessions }
        val avgMs = totalMs / HEALTH_DAYS

        val best = windowDays.maxByOrNull { it.playbackMs }
        val bestLabel = if (best != null && best.playbackMs > 0L) {
            runCatching {
                val parsed = dayFmt.parse(best.date)
                if (parsed != null) SimpleDateFormat("EEE", Locale.US).format(parsed) else best.date
            }.getOrDefault(best.date)
        } else {
            "—"
        }

        val drift = batteryHealthDrift()
        val chargeCare = (40 - (deepDrops * 8).coerceAtMost(40)).toDouble()
        val balanceCare = if (drift.sessionCount > 0) {
            (30.0 - (drift.driftPercent * 0.5).coerceAtMost(30.0))
        } else {
            null
        }
        val avgHours = avgMs / 3_600_000.0
        val useCare = (30.0 - ((avgHours - 4.0).coerceAtLeast(0.0) * 6.0).coerceAtMost(30.0))

        var weighted = chargeCare * 40.0 + useCare * 30.0
        var weight = 70.0
        if (balanceCare != null) {
            weighted += balanceCare * 30.0
            weight += 30.0
        }
        val score = (weighted / weight).roundToInt().coerceIn(0, 100)
        val hasData = totalMs > 0L || activeDays > 0

        val grade = when {
            !hasData -> "Collecting"
            score >= 85 -> "Excellent"
            score >= 70 -> "Good"
            score >= 55 -> "Fair"
            else -> "Needs care"
        }

        val summary = when {
            !hasData ->
                "PodPal is learning your pattern. Use your AirPods for a few days and this card fills in."
            chargeCare <= 20.0 ->
                "Your buds often ran below 20%. Charge earlier to slow cell wear."
            balanceCare != null && balanceCare <= 15.0 ->
                "One bud drains faster than the other. Alternate which bud goes in first, or swap ears."
            useCare <= 15.0 ->
                "Long daily sessions. Short breaks help both your ears and the cells."
            else ->
                "Cells look healthy. Keep charges in the 20-90% range and they will last longer."
        }

        return PodHealth(
            hasData = hasData,
            score = score,
            grade = grade,
            summary = summary,
            activeDays = activeDays,
            totalMs = totalMs,
            avgMs = avgMs,
            bestDayLabel = bestLabel,
            bestDayMs = best?.playbackMs ?: 0L,
            deepDrops = deepDrops,
            chargeSessions = chargeSessions,
            bars = bars,
        )
    }

    data class DailyStat(
        val date: String,
        val playbackMs: Long,
        val interruptions: Int,
        val connections: Int,
        val chargeSessions: Int,
        val deepDrops: Int,
        val longestSessionMs: Long = 0L,
    )

    data class WrappedDay(
        val label: String,
        val playbackMs: Long,
        val chargeSessions: Int,
        val isToday: Boolean,
    )

    data class WeeklyWrapped(
        val totalMs: Long,
        val avgMs: Long,
        val activeDays: Int,
        val longestSessionMs: Long,
        val chargeSessions: Int,
        val chargeDays: Int,
        val bestDayLabel: String,
        val bestDayMs: Long,
        val connections: Int,
        val days: List<WrappedDay>,
    )

    /** Last 7 days of listening, longest session and charging habits. */
    fun weeklyWrapped(): WeeklyWrapped {
        ensureToday()
        val archived = dailyStats().associateBy { it.date }
        val today = DailyStat(
            date = todayKey(),
            playbackMs = playbackMsToday(),
            interruptions = interruptionsToday(),
            connections = connectionsToday(),
            chargeSessions = sp.getInt(KEY_CHARGES, 0),
            deepDrops = sp.getInt(KEY_DEEP_DROPS, 0),
            longestSessionMs = maxOf(
                sp.getLong(KEY_LONGEST_SESSION, 0L),
                sp.getLong(KEY_CURRENT_SESSION, 0L),
            ),
        )
        val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val nameFmt = SimpleDateFormat("EEE", Locale.US)
        val cal = java.util.Calendar.getInstance()
        var totalMs = 0L
        var longest = 0L
        var charges = 0
        var chargeDays = 0
        var activeDays = 0
        var connections = 0
        var bestLabel = "—"
        var bestMs = 0L
        val days = ArrayList<WrappedDay>(7)
        for (back in 6 downTo 0) {
            cal.time = Date()
            cal.add(java.util.Calendar.DAY_OF_YEAR, -back)
            val key = dayFmt.format(cal.time)
            val stat = if (key == today.date) today else archived[key]
            val playbackMs = stat?.playbackMs ?: 0L
            val chargeSessions = stat?.chargeSessions ?: 0
            days += WrappedDay(
                label = nameFmt.format(cal.time),
                playbackMs = playbackMs,
                chargeSessions = chargeSessions,
                isToday = back == 0,
            )
            if (stat == null) continue
            totalMs += stat.playbackMs
            if (stat.longestSessionMs > longest) longest = stat.longestSessionMs
            charges += stat.chargeSessions
            if (stat.chargeSessions > 0) chargeDays++
            connections += stat.connections
            if (stat.playbackMs >= 60_000L) activeDays++
            if (stat.playbackMs > bestMs) {
                bestMs = stat.playbackMs
                bestLabel = nameFmt.format(cal.time)
            }
        }
        return WeeklyWrapped(
            totalMs = totalMs,
            avgMs = totalMs / 7,
            activeDays = activeDays,
            longestSessionMs = longest,
            chargeSessions = charges,
            chargeDays = chargeDays,
            bestDayLabel = bestLabel,
            bestDayMs = bestMs,
            connections = connections,
            days = days,
        )
    }

    data class HealthBar(
        val label: String,
        val ms: Long,
        val isToday: Boolean,
        val dateText: String = label,
        val drops: Int = 0,
        val charges: Int = 0,
    )

    data class PodHealth(
        val hasData: Boolean,
        val score: Int,
        val grade: String,
        val summary: String,
        val activeDays: Int,
        val totalMs: Long,
        val avgMs: Long,
        val bestDayLabel: String,
        val bestDayMs: Long,
        val deepDrops: Int,
        val chargeSessions: Int,
        val bars: List<HealthBar>,
    )

    companion object {
        data class DrainSession(
        val timeMs: Long,
        val leftRate: Double,
        val rightRate: Double,
    )

    data class BatteryDriftSummary(
        val sessionCount: Int,
        val daysTracked: Int,
        val avgLeftRate: Double?,
        val avgRightRate: Double?,
        val driftPercent: Int,
        val status: String,
        val summary: String,
    )

    private val lock = Any()
        private const val KEY_DATE = "usage_date"
        private const val KEY_PLAYBACK_MS = "playback_ms"
        private const val KEY_INTERRUPTIONS = "interruptions"
        private const val KEY_CONNECTIONS = "connections"
        private const val KEY_EVENTS = "history_events"
        private const val KEY_SAMPLES = "battery_samples"
        private const val KEY_DRIFT_HISTORY = "drain_drift_history"
        private const val KEY_DAILY = "daily_stats"
        private const val KEY_CHARGES = "charge_sessions"
        private const val KEY_DEEP_DROPS = "deep_drops"
        private const val KEY_LAST_DEEP_DROP = "last_deep_drop"
        private const val KEY_LONGEST_SESSION = "longest_session_ms"
        private const val KEY_CURRENT_SESSION = "current_session_ms"
        private const val KEY_LAST_TICK = "last_playback_tick"
        private val LEGACY_KEYS = setOf(
            KEY_DATE, KEY_PLAYBACK_MS, KEY_INTERRUPTIONS, KEY_CONNECTIONS,
            KEY_EVENTS, KEY_SAMPLES, KEY_DRIFT_HISTORY, KEY_DAILY,
            KEY_CHARGES, KEY_DEEP_DROPS, KEY_LAST_DEEP_DROP,
            KEY_LONGEST_SESSION, KEY_CURRENT_SESSION, KEY_LAST_TICK,
        )
        private const val MAX_EVENTS = 30
        private const val MAX_SAMPLES = 120
        private const val MAX_DRIFT_SESSIONS = 90
        private const val SAMPLE_INTERVAL_MS = 60_000L
        private const val SESSION_GAP_MS = 15 * 60_000L
        private const val WINDOW_MS = 24 * 60 * 60_000L
        private const val DRIFT_WINDOW_MS = 60L * 24 * 60 * 60_000L

        /** Days shown on the pod health card. */
        const val HEALTH_DAYS = 10
        private const val HISTORY_DAYS = 14
        private const val DAY_MS = 24 * 60 * 60_000L
        private const val DEEP_DROP_LEVEL = 20
        private const val DEEP_DROP_COOLDOWN_MS = 3 * 60 * 60_000L

        /** One day of listening counts as active above this. */
        private const val ACTIVE_DAY_MS = 60_000L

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
