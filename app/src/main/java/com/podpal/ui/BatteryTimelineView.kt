package com.podpal.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.podpal.R
import com.podpal.data.BatteryHistory
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/**
 * Clean, Apple iOS Battery-inspired timeline graph.
 *
 * Key readability improvements:
 * - Adaptive time window: scales cleanly to actual data span (min 30m, max 24h)
 *   so short sessions fill the chart instead of squeezing into the right corner.
 * - Smooth cubic Bezier curves with soft gradient fills and dashed 0/50/100% gridlines.
 * - Interactive touch scrubbing to inspect exact L / R / Case % at any point.
 */
class BatteryTimelineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private var samples: List<BatteryHistory.Sample> = emptyList()
    private var scrubX: Float? = null

    private val density = resources.displayMetrics.density
    private val plot = RectF()

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.4f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        pathEffect = DashPathEffect(floatArrayOf(dp(3f), dp(4f)), 0f)
    }
    private val scrubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(10f) }
    private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(10.5f)
        isFakeBoldText = true
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(12.5f)
        textAlign = Paint.Align.CENTER
    }

    private val series = listOf(
        Series("L", R.color.apple_blue) { it.left },
        Series("R", R.color.apple_purple) { it.right },
        Series("C", R.color.apple_orange) { it.case },
    )

    private class Series(
        val shortLabel: String,
        val colorRes: Int,
        val value: (BatteryHistory.Sample) -> Int?,
    )

    private var revealFraction = 1f
    private var revealAnimator: android.animation.ValueAnimator? = null

    override fun onDetachedFromWindow() {
        revealAnimator?.cancel()
        revealFraction = 1f
        super.onDetachedFromWindow()
    }

    fun setSamples(newSamples: List<BatteryHistory.Sample>) {
        if (newSamples == samples) return
        if (samples.size < 2 && newSamples.size >= 2 && context.motionLevel() > 0) {
            revealAnimator?.cancel()
            revealAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1050
                addUpdateListener {
                    revealFraction = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
        samples = newSamples
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (samples.size < 2 || plot.isEmpty) return super.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) revealAnimator?.end()
        when (event.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                scrubX = event.x.coerceIn(plot.left, plot.right)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                scrubX = null
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val now = System.currentTimeMillis()
        val recent = samples.filter { it.time in (now - BatteryHistory.WINDOW_MS)..now }

        // Adaptive window: fit actual data span (min 10m, max 24h) so curves fill the chart cleanly.
        val oldest = recent.firstOrNull()?.time ?: now
        val rawSpan = (now - oldest).coerceAtLeast(MIN_SPAN_MS)
        val spanMs = when {
            rawSpan <= 6 * HOUR_MS -> (rawSpan * 1.10).toLong().coerceIn(MIN_SPAN_MS, 6 * HOUR_MS)
            rawSpan <= 12 * HOUR_MS -> 12 * HOUR_MS
            else -> BatteryHistory.WINDOW_MS
        }
        val start = now - spanMs

        val left = dp(34f)
        val top = dp(14f)
        val right = width.toFloat() - dp(10f)
        val bottom = height.toFloat() - dp(22f)
        if (right <= left || bottom <= top) return
        plot.set(left, top, right, bottom)

        val gridColor = ContextCompat.getColor(context, R.color.divider)
        val labelColor = ContextCompat.getColor(context, R.color.text_tertiary)
        val hintColor = ContextCompat.getColor(context, R.color.text_secondary)
        val primaryColor = ContextCompat.getColor(context, R.color.text_primary)
        val pillBgColor = ContextCompat.getColor(context, R.color.apple_pill_bg)

        // Horizontal dashed gridlines at 100%, 75%, 50%, 25%, 0%
        gridPaint.color = gridColor
        textPaint.color = labelColor
        textPaint.textAlign = Paint.Align.RIGHT
        for (value in intArrayOf(100, 75, 50, 25, 0)) {
            val y = yFor(value)
            gridPaint.alpha = if (value == 100 || value == 50 || value == 0) 255 else 110
            canvas.drawLine(left, y, right, y, gridPaint)
            if (value == 100 || value == 50 || value == 0) {
                canvas.drawText("$value%", left - dp(6f), y + dp(3.5f), textPaint)
            }
        }
        gridPaint.alpha = 255

        // Clean clock labels (Start, Mid, Now)
        val formatter = DateTimeFormatter.ofPattern("h:mm a")
        val zone = ZoneId.systemDefault()
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(
            Instant.ofEpochMilli(start).atZone(zone).format(formatter),
            left,
            height - dp(5f),
            textPaint,
        )
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawText(
            Instant.ofEpochMilli(start + spanMs / 2).atZone(zone).format(formatter),
            (left + right) / 2f,
            height - dp(5f),
            textPaint,
        )
        textPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("Now", right, height - dp(5f), textPaint)

        if (recent.size < 2) {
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
        canvas.clipRect(plot.left - dp(4f), plot.top - dp(4f), plot.left + plot.width() * revealFraction + dp(4f), plot.bottom + dp(4f))
        for (entry in series) drawSeries(canvas, recent, entry, start, spanMs)
        canvas.restore()

        // Interactive scrub tooltip if user touches the chart
        val sx = scrubX
        if (sx != null) {
            val targetTime = start + ((sx - plot.left) / plot.width() * spanMs).toLong()
            val nearest = recent.minByOrNull { abs(it.time - targetTime) }
            if (nearest != null) {
                val nx = xFor(nearest.time, start, spanMs)
                scrubPaint.color = hintColor
                canvas.drawLine(nx, plot.top, nx, plot.bottom, scrubPaint)

                for (entry in series) {
                    val v = entry.value(nearest) ?: continue
                    val col = ContextCompat.getColor(context, entry.colorRes)
                    dotPaint.color = col
                    canvas.drawCircle(nx, yFor(v), dp(4f), dotPaint)
                }

                val timeStr = Instant.ofEpochMilli(nearest.time).atZone(zone).format(formatter)
                val parts = buildList {
                    nearest.left?.let { add("L $it%") }
                    nearest.right?.let { add("R $it%") }
                    nearest.case?.let { add("C $it%") }
                }.joinToString(" · ")
                val badge = "$timeStr  $parts"

                pillBgPaint.color = pillBgColor
                pillTextPaint.color = primaryColor
                val tw = pillTextPaint.measureText(badge)
                val pw = tw + dp(16f)
                val ph = dp(20f)
                val px = (nx - pw / 2f).coerceIn(plot.left, (plot.right - pw).coerceAtLeast(plot.left))
                val py = dp(0f)
                canvas.drawRoundRect(px, py, px + pw, py + ph, dp(10f), dp(10f), pillBgPaint)
                canvas.drawText(badge, px + dp(8f), py + dp(14f), pillTextPaint)
            }
        }
    }

    private fun drawSeries(
        canvas: Canvas,
        recent: List<BatteryHistory.Sample>,
        entry: Series,
        start: Long,
        spanMs: Long,
    ) {
        val points = recent.filter { entry.value(it) != null }
        if (points.isEmpty()) return

        val color = ContextCompat.getColor(context, entry.colorRes)
        var index = 0
        while (index < points.size) {
            var end = index
            while (end + 1 < points.size && points[end + 1].time - points[end].time <= GAP_MS) {
                end++
            }
            if (end > index) {
                drawSmoothSegment(canvas, points.subList(index, end + 1), start, spanMs, entry, color)
            }
            index = end + 1
        }

        // Latest reading indicator dot + subtle halo
        val latest = points.last()
        val value = entry.value(latest) ?: return
        val lx = xFor(latest.time, start, spanMs)
        val ly = yFor(value)
        haloPaint.color = Color.argb(60, Color.red(color), Color.green(color), Color.blue(color))
        canvas.drawCircle(lx, ly, dp(5.5f), haloPaint)
        dotPaint.color = color
        canvas.drawCircle(lx, ly, dp(3f), dotPaint)
    }

    private fun drawSmoothSegment(
        canvas: Canvas,
        points: List<BatteryHistory.Sample>,
        start: Long,
        spanMs: Long,
        entry: Series,
        color: Int,
    ) {
        val line = Path()
        val fill = Path()
        val coords = points.mapNotNull { sample ->
            val v = entry.value(sample) ?: return@mapNotNull null
            xFor(sample.time, start, spanMs) to yFor(v)
        }
        if (coords.size < 2) return

        line.moveTo(coords[0].first, coords[0].second)
        fill.moveTo(coords[0].first, coords[0].second)

        for (i in 1 until coords.size) {
            val (x0, y0) = coords[i - 1]
            val (x1, y1) = coords[i]
            val cx = (x0 + x1) / 2f
            line.cubicTo(cx, y0, cx, y1, x1, y1)
            fill.cubicTo(cx, y0, cx, y1, x1, y1)
        }

        fill.lineTo(coords.last().first, plot.bottom)
        fill.lineTo(coords.first().first, plot.bottom)
        fill.close()

        fillPaint.shader = LinearGradient(
            0f,
            plot.top,
            0f,
            plot.bottom,
            Color.argb(26, Color.red(color), Color.green(color), Color.blue(color)),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP,
        )
        canvas.drawPath(fill, fillPaint)

        linePaint.color = color
        canvas.drawPath(line, linePaint)

        if (coords.size <= 14) {
            dotPaint.color = color
            for ((cx, cy) in coords) {
                canvas.drawCircle(cx, cy, dp(2.2f), dotPaint)
            }
        }
    }

    private fun xFor(time: Long, start: Long, spanMs: Long): Float =
        plot.left + (time - start).toFloat() / spanMs * plot.width()

    private fun yFor(percent: Int): Float =
        plot.bottom - percent.coerceIn(0, 100) / 100f * plot.height()

    private fun dp(value: Float): Float = value * density

    private companion object {
        const val MINUTE_MS = 60 * 1000L
        const val HOUR_MS = 60 * MINUTE_MS
        const val MIN_SPAN_MS = 10 * MINUTE_MS
        const val GAP_MS = 25 * MINUTE_MS
    }
}
