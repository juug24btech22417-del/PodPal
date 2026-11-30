package com.podpal.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.podpal.R
import com.podpal.data.BatteryHistory
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Minimal iOS-style 24 hour battery timeline. Draws one line per series from the real
 * samples only: missing readings leave a gap instead of being bridged or smoothed away.
 */
class BatteryTimelineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private var samples: List<BatteryHistory.Sample> = emptyList()

    private val density = resources.displayMetrics.density
    private val plot = RectF()

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(9f) }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(12f)
        textAlign = Paint.Align.CENTER
    }

    private val series = listOf(
        Series(R.color.apple_blue) { it.left },
        Series(R.color.apple_purple) { it.right },
        Series(R.color.apple_orange) { it.case },
    )

    private class Series(val colorRes: Int, val value: (BatteryHistory.Sample) -> Int?)

    fun setSamples(newSamples: List<BatteryHistory.Sample>) {
        if (newSamples == samples) return
        samples = newSamples
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val now = System.currentTimeMillis()
        val start = now - BatteryHistory.WINDOW_MS
        val left = dp(26f)
        val top = dp(8f)
        val right = width.toFloat() - dp(2f)
        val bottom = height.toFloat() - dp(18f)
        if (right <= left || bottom <= top) return
        plot.set(left, top, right, bottom)

        val gridColor = ContextCompat.getColor(context, R.color.divider)
        val labelColor = ContextCompat.getColor(context, R.color.text_tertiary)
        val hintColor = ContextCompat.getColor(context, R.color.text_secondary)

        // Horizontal grid + percentage labels.
        gridPaint.color = gridColor
        textPaint.color = labelColor
        textPaint.textAlign = Paint.Align.RIGHT
        for (value in intArrayOf(100, 75, 50, 25, 0)) {
            val y = yFor(value)
            canvas.drawLine(left, y, right, y, gridPaint)
            if (value % 50 == 0) {
                canvas.drawText(value.toString(), left - dp(6f), y + dp(3f), textPaint)
            }
        }

        // Clock labels every six hours.
        textPaint.textAlign = Paint.Align.CENTER
        val formatter = DateTimeFormatter.ofPattern("HH:mm")
        val zone = ZoneId.systemDefault()
        for (i in 0..4) {
            val time = start + i * SIX_HOURS_MS
            val x = xFor(time, start)
            val label = Instant.ofEpochMilli(time).atZone(zone).format(formatter)
            val safeX = x.coerceIn(left + dp(16f), right - dp(16f))
            canvas.drawText(label, safeX, height - dp(4f), textPaint)
        }

        val plotted = samples.count { it.time in start..now }
        if (plotted < 2) {
            emptyPaint.color = hintColor
            canvas.drawText(
                context.getString(R.string.collecting_data),
                (left + right) / 2f,
                (top + bottom) / 2f,
                emptyPaint,
            )
            return
        }

        canvas.save()
        canvas.clipRect(plot.left, plot.top - dp(2f), plot.right, plot.bottom + dp(2f))
        for (entry in series) drawSeries(canvas, entry, start, now)
        canvas.restore()
    }

    private fun drawSeries(canvas: Canvas, entry: Series, start: Long, now: Long) {
        val points = samples.filter { it.time in start..now && entry.value(it) != null }
        if (points.isEmpty()) return

        val color = ContextCompat.getColor(context, entry.colorRes)
        var index = 0
        while (index < points.size) {
            var end = index
            while (end + 1 < points.size &&
                points[end + 1].time - points[end].time <= GAP_MS
            ) {
                end++
            }
            if (end > index) {
                drawSegment(canvas, points.subList(index, end + 1), start, entry, color)
            }
            index = end + 1
        }

        // Mark the most recent real reading so the current level is readable at a glance.
        val latest = points.last()
        val value = entry.value(latest) ?: return
        dotPaint.color = color
        canvas.drawCircle(
            xFor(latest.time, start),
            yFor(value),
            dp(2.5f),
            dotPaint,
        )
    }

    private fun drawSegment(
        canvas: Canvas,
        points: List<BatteryHistory.Sample>,
        start: Long,
        entry: Series,
        color: Int,
    ) {
        val line = Path()
        val fill = Path()
        points.forEachIndexed { i, sample ->
            val value = entry.value(sample) ?: return@forEachIndexed
            val x = xFor(sample.time, start)
            val y = yFor(value)
            if (i == 0) {
                line.moveTo(x, y)
                fill.moveTo(x, y)
            } else {
                line.lineTo(x, y)
                fill.lineTo(x, y)
            }
        }

        fill.lineTo(xFor(points.last().time, start), plot.bottom)
        fill.lineTo(xFor(points.first().time, start), plot.bottom)
        fill.close()

        fillPaint.shader = LinearGradient(
            0f,
            plot.top,
            0f,
            plot.bottom,
            Color.argb(18, Color.red(color), Color.green(color), Color.blue(color)),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP,
        )
        canvas.drawPath(fill, fillPaint)

        linePaint.color = color
        canvas.drawPath(line, linePaint)
    }

    private fun xFor(time: Long, start: Long): Float =
        plot.left + (time - start).toFloat() / BatteryHistory.WINDOW_MS * plot.width()

    private fun yFor(percent: Int): Float =
        plot.bottom - percent.coerceIn(0, 100) / 100f * plot.height()

    private fun dp(value: Float): Float = value * density

    private companion object {
        const val GAP_MS = 20 * 60 * 1000L
        const val SIX_HOURS_MS = 6 * 60 * 60 * 1000L
    }
}
