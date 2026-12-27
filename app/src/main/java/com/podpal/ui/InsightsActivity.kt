package com.podpal.ui

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.podpal.R
import com.podpal.data.BatteryHistory
import com.podpal.data.Prefs
import com.podpal.data.UsageTracker
import com.podpal.databinding.ActivityInsightsBinding
import com.podpal.service.PodMonitorService
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class InsightsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityInsightsBinding
    private lateinit var usage: UsageTracker
    private lateinit var history: BatteryHistory

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityInsightsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.sections.revealSections()

        usage = UsageTracker(this)
        history = BatteryHistory(this)

        binding.toolbar.setNavigationOnClickListener {
            Haptics.tick(it)
            finish()
        }

        binding.wrappedCard.setOnClickListener {
            Haptics.tap(it)
            startActivity(android.content.Intent(this, WrappedActivity::class.java))
        }

        binding.healthBars.onBarSelected = { bar ->
            val dayName = if (bar.isToday) "Today (${bar.dateText})" else bar.dateText
            val dur = if (bar.ms > 0L) "${UsageTracker.formatDuration(bar.ms)} listening" else "No listening"
            val extras = buildList {
                if (bar.charges > 0) add("${bar.charges} charge${if (bar.charges == 1) "" else "s"}")
                if (bar.drops > 0) add("${bar.drops} deep drop${if (bar.drops == 1) "" else "s"}")
            }
            binding.tvHealthBarDetail.text = if (extras.isEmpty()) {
                "$dayName · $dur"
            } else {
                "$dayName · $dur · ${extras.joinToString(" · ")}"
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                PodMonitorService.state.collect { render() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        // Pod Wrapped is available on Sunday only; it disappears from Monday on.
        val wrappedDay = WrappedSchedule.isPopupDay()
        binding.wrappedCard.visibility = if (wrappedDay) View.VISIBLE else View.GONE
        if (wrappedDay) {
            val wrapped = usage.weeklyWrapped()
            binding.tvWrappedSummary.text = "${UsageTracker.formatDuration(wrapped.totalMs)} in 7 days · Longest ${UsageTracker.formatDuration(wrapped.longestSessionMs)} · ${wrapped.chargeSessions} top-ups"
        }
        binding.tvPlaybackToday.text = UsageTracker.formatDuration(usage.playbackMsToday())
        binding.tvInterruptionsToday.text = usage.interruptionsToday().toString()
        binding.tvConnectionsToday.text = usage.connectionsToday().toString()

        history.seedLastKnown(Prefs(this))
        binding.batteryGraph.setSamples(history.recent())

        renderHealth()

        val insights = usage.buildInsights(this)
        binding.tvInsightsList.text = insights.joinToString("\n") { "• $it" }

        val drift = usage.batteryHealthDrift()
        binding.tvDriftStatus.text = drift.status
        val statusColor = when (drift.status) {
            "Healthy" -> R.color.apple_green
            "Mild Drift" -> R.color.apple_orange
            "Uneven Wear" -> R.color.apple_orange
            else -> R.color.text_secondary
        }
        binding.tvDriftStatus.setTextColor(ContextCompat.getColor(this, statusColor))
        binding.tvDriftRates.text = if (drift.avgLeftRate != null && drift.avgRightRate != null) {
            binding.driftBarsRow.visibility = View.VISIBLE
            val maxR = maxOf(drift.avgLeftRate, drift.avgRightRate, 1.0)
            binding.pbDriftLeft.setProgressCompat(((drift.avgLeftRate / maxR) * 100).toInt().coerceIn(8, 100), true)
            binding.pbDriftRight.setProgressCompat(((drift.avgRightRate / maxR) * 100).toInt().coerceIn(8, 100), true)
            "Left: ~${kotlin.math.round(drift.avgLeftRate).toInt()}%/hr  ·  Right: ~${kotlin.math.round(drift.avgRightRate).toInt()}%/hr  ·  Drift ${drift.driftPercent}%"
        } else {
            binding.driftBarsRow.visibility = View.GONE
            "Left: —  ·  Right: —"
        }
        binding.tvDriftSummary.text = drift.summary

        renderHistoryList(usage.events())
    }

    // ─── 10-DAY POD HEALTH CARD ───────────────────────────────────────────────

    private var displayedScore = 0
    private var scoreAnimator: android.animation.ValueAnimator? = null
    private var healthRenderedAt = 0L

    private fun renderHealth() {
        // State updates arrive about once a second; the card only needs a
        // rebuild every few seconds and its bars barely move faster than that.
        val now = System.currentTimeMillis()
        if (now - healthRenderedAt < HEALTH_REFRESH_MS) return
        healthRenderedAt = now

        val health = usage.podHealth()
        binding.healthBars.contentDescription = getString(R.string.health_bars_desc)

        binding.healthBars.setBars(health.bars)
        binding.tvHealthActive.text = "${health.activeDays}/${UsageTracker.HEALTH_DAYS}"
        binding.tvHealthTotal.text = UsageTracker.formatDuration(health.totalMs)
        binding.tvHealthAvg.text = UsageTracker.formatDuration(health.avgMs)
        binding.tvHealthDrops.text = health.deepDrops.toString()
        binding.tvHealthCharges.text = health.chargeSessions.toString()
        binding.tvHealthBest.text = health.bestDayLabel
        binding.tvHealthSummary.text = health.summary

        val gradeRes = when (health.grade) {
            "Excellent" -> R.string.health_grade_excellent
            "Good" -> R.string.health_grade_good
            "Fair" -> R.string.health_grade_fair
            "Needs care" -> R.string.health_grade_needs_care
            else -> R.string.health_grade_collecting
        }
        val gradeColor = when (health.grade) {
            "Excellent", "Good" -> R.color.apple_green
            "Fair" -> R.color.apple_orange
            "Needs care" -> R.color.apple_red
            else -> R.color.text_secondary
        }
        binding.tvHealthGrade.setText(gradeRes)
        binding.tvHealthGrade.setTextColor(ContextCompat.getColor(this, gradeColor))
        binding.tvHealthDrops.setTextColor(
            ContextCompat.getColor(this, if (health.deepDrops == 0) R.color.apple_green else R.color.apple_orange),
        )

        if (health.grade == "Collecting") {
            scoreAnimator?.cancel()
            binding.tvHealthScore.setText(R.string.health_none)
        } else {
            animateScore(health.score)
        }
    }

    private companion object {
        const val HEALTH_REFRESH_MS = 5_000L
    }

    override fun onDestroy() {
        scoreAnimator?.cancel()
        scoreAnimator = null
        super.onDestroy()
    }

    private fun animateScore(target: Int) {
        scoreAnimator?.cancel()
        if (displayedScore == target || motionLevel() == 0) {
            binding.tvHealthScore.text = target.toString()
            return
        }
        scoreAnimator = android.animation.ValueAnimator.ofInt(displayedScore, target).apply {
            duration = 520
            interpolator = androidx.interpolator.view.animation.FastOutSlowInInterpolator()
            addUpdateListener {
                val value = it.animatedValue as Int
                displayedScore = value
                binding.tvHealthScore.text = value.toString()
            }
            start()
        }
    }

    private fun renderHistoryList(events: List<UsageTracker.HistoryEvent>) {
        binding.historyContainer.removeAllViews()
        val primary = ContextCompat.getColor(this, R.color.text_primary)
        val secondary = ContextCompat.getColor(this, R.color.text_secondary)
        val dividerColor = ContextCompat.getColor(this, R.color.divider)
        val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
        val padH = (16 * resources.displayMetrics.density).toInt()
        val padV = (12 * resources.displayMetrics.density).toInt()

        if (events.isEmpty()) {
            val empty = TextView(this).apply {
                text = "No connection or interruption events recorded yet."
                setTextColor(secondary)
                textSize = 13f
                setPadding(padH, padV, padH, padV)
            }
            binding.historyContainer.addView(empty)
            return
        }

        events.take(20).forEachIndexed { idx, event ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(padH, padV, padH, padV)
            }

            val dotColor = ContextCompat.getColor(
                this,
                when {
                    event.type.contains("Connected", ignoreCase = true) -> R.color.apple_green
                    event.type.contains("Interruption", ignoreCase = true) -> R.color.apple_orange
                    event.type.contains("Charging", ignoreCase = true) -> R.color.apple_green
                    event.type.contains("Audio", ignoreCase = true) -> R.color.apple_blue
                    else -> R.color.text_secondary
                },
            )
            val dotSize = (8 * resources.displayMetrics.density).toInt()
            val dot = View(this).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(dotColor)
                }
                layoutParams = LinearLayout.LayoutParams(dotSize, dotSize).apply {
                    marginEnd = (12 * resources.displayMetrics.density).toInt()
                }
            }

            val leftCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val title = TextView(this).apply {
                text = event.type
                setTextColor(primary)
                textSize = 14.5f
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            }
            val sub = TextView(this).apply {
                text = event.detail
                setTextColor(secondary)
                textSize = 12f
            }
            leftCol.addView(title)
            leftCol.addView(sub)

            val time = TextView(this).apply {
                text = fmt.format(Date(event.timeMs))
                setTextColor(secondary)
                textSize = 12f
            }

            row.addView(dot)
            row.addView(leftCol)
            row.addView(time)
            binding.historyContainer.addView(row)

            if (idx < events.take(20).lastIndex) {
                val div = View(this).apply {
                    setBackgroundColor(dividerColor)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        1,
                    ).apply {
                        marginStart = padH
                    }
                }
                binding.historyContainer.addView(div)
            }
        }
    }
}
