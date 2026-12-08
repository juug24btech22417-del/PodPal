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

        usage = UsageTracker(this)
        history = BatteryHistory(this)

        binding.toolbar.setNavigationOnClickListener {
            Haptics.tick(it)
            finish()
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
        binding.tvPlaybackToday.text = UsageTracker.formatDuration(usage.playbackMsToday())
        binding.tvInterruptionsToday.text = usage.interruptionsToday().toString()
        binding.tvConnectionsToday.text = usage.connectionsToday().toString()

        history.seedLastKnown(Prefs(this))
        binding.batteryGraph.setSamples(history.recent())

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
            "Left: ~${kotlin.math.round(drift.avgLeftRate).toInt()}%/hr  ·  Right: ~${kotlin.math.round(drift.avgRightRate).toInt()}%/hr  ·  Drift ${drift.driftPercent}%"
        } else {
            "Left: —  ·  Right: —"
        }
        binding.tvDriftSummary.text = drift.summary

        renderHistoryList(usage.events())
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

            val leftCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val title = TextView(this).apply {
                text = event.type
                setTextColor(primary)
                textSize = 15f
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
