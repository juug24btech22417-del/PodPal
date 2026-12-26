package com.podpal.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import com.podpal.R
import com.podpal.data.UsageTracker
import kotlin.math.min

/** Seven-day listening chart drawn to match PodPal's soft cards. */
class WrappedBarsView(context: Context) : View(context) {
    private var days: List<UsageTracker.WrappedDay> = emptyList()
    private var progress = 1f
    private var anim: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density

    fun setDays(list: List<UsageTracker.WrappedDay>) {
        days = list
        anim?.cancel()
        if (context.motionLevel() == 0 || list.isEmpty()) {
            progress = 1f
            invalidate()
            return
        }
        progress = 0f
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 820L
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (days.isEmpty()) return
        val w = width.toFloat()
        val h = height.toFloat()
        val labelH = 22f * d
        val chartH = h - labelH
        val gap = 9f * d
        val barW = (w - gap * (days.size - 1)) / days.size
        val maxMs = days.maxOf { it.playbackMs }.coerceAtLeast(1L)
        val bestIndex = days.indices.maxByOrNull { days[it].playbackMs } ?: -1
        val primary = context.getColor(R.color.apple_blue)
        val secondary = context.getColor(R.color.text_secondary)
        val track = context.getColor(R.color.bar_track)

        days.forEachIndexed { i, day ->
            val left = i * (barW + gap)
            val right = left + barW
            val radius = barW * 0.34f
            // Empty track
            paint.style = Paint.Style.FILL
            paint.color = track
            paint.alpha = 90
            canvas.drawRoundRect(RectF(left, 2f * d, right, chartH - 2f * d), radius, radius, paint)
            paint.alpha = 255

            if (day.playbackMs > 0L) {
                val frac = (day.playbackMs.toFloat() / maxMs) * progress
                val barH = (chartH - 4f * d) * frac
                val top = chartH - 2f * d - barH
                val highlight = i == bestIndex || day.isToday
                paint.color = if (highlight) primary else primary
                paint.alpha = if (highlight) 255 else 110
                canvas.drawRoundRect(RectF(left, top, right, chartH - 2f * d), radius, radius, paint)
                paint.alpha = 255
            } else {
                // Tiny dot so an empty day still reads as a day
                paint.color = secondary
                paint.alpha = 80
                canvas.drawRoundRect(
                    RectF(left + barW * 0.28f, chartH - 10f * d, right - barW * 0.28f, chartH - 4f * d),
                    6f * d,
                    6f * d,
                    paint,
                )
                paint.alpha = 255
            }

            paint.color = if (day.isToday) primary else secondary
            paint.textSize = 10.5f * d
            paint.textAlign = Paint.Align.CENTER
            paint.typeface = if (day.isToday) {
                Typeface.create("sans-serif-medium", Typeface.NORMAL)
            } else {
                Typeface.DEFAULT
            }
            canvas.drawText(day.label, (left + right) / 2f, chartH + 14f * d, paint)
        }
    }
}

/** Circular meter for the longest session card. */
class WrappedRingView(context: Context) : View(context) {
    private var fraction = 0f
    private var progress = 1f
    private var anim: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density

    fun setFraction(value: Float) {
        fraction = value.coerceIn(0f, 1f)
        anim?.cancel()
        if (context.motionLevel() == 0 || fraction <= 0f) {
            progress = 1f
            invalidate()
            return
        }
        progress = 0f
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900L
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        val stroke = 13f * d
        val radius = (size - stroke) / 2f - 6f * d

        // Soft track
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = context.getColor(R.color.ring_track)
        canvas.drawCircle(cx, cy, radius, paint)

        // Inner hairline ring for depth
        paint.strokeWidth = 1f * d
        paint.color = context.getColor(R.color.divider)
        canvas.drawCircle(cx, cy, radius - stroke * 1.15f, paint)

        val sweep = 360f * fraction * progress
        if (sweep > 0f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = context.getColor(R.color.apple_blue)
            val rect = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
            canvas.drawArc(rect, -90f, sweep, false, paint)

            // Highlight dot at the leading end
            val angle = Math.toRadians((-90f + sweep).toDouble())
            val dotX = cx + (radius * kotlin.math.cos(angle)).toFloat()
            val dotY = cy + (radius * kotlin.math.sin(angle)).toFloat()
            paint.style = Paint.Style.FILL
            paint.color = context.getColor(R.color.apple_green)
            canvas.drawCircle(dotX, dotY, stroke * 0.42f, paint)
        }
    }
}

/** Seven-day charging grid: up to three pips per day for top-ups. */
class WrappedPipsView(context: Context) : View(context) {
    private var days: List<UsageTracker.WrappedDay> = emptyList()
    private var progress = 1f
    private var anim: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density

    fun setDays(list: List<UsageTracker.WrappedDay>) {
        days = list
        anim?.cancel()
        if (context.motionLevel() == 0 || list.isEmpty()) {
            progress = 1f
            invalidate()
            return
        }
        progress = 0f
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 760L
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (days.isEmpty()) return
        val w = width.toFloat()
        val h = height.toFloat()
        val labelH = 22f * d
        val gridH = h - labelH
        val gap = 10f * d
        val colW = (w - gap * (days.size - 1)) / days.size
        val pipGap = 5f * d
        val pipH = (gridH - pipGap * 2f) / 3f
        val green = context.getColor(R.color.apple_green)
        val track = context.getColor(R.color.bar_track)
        val primary = context.getColor(R.color.apple_blue)
        val secondary = context.getColor(R.color.text_secondary)

        days.forEachIndexed { i, day ->
            val left = i * (colW + gap)
            val right = left + colW
            val filled = day.chargeSessions.coerceAtMost(3)
            for (slot in 0..2) {
                val top = gridH - (slot + 1) * pipH - slot * pipGap
                val isFilled = slot < filled
                paint.style = Paint.Style.FILL
                paint.color = if (isFilled) green else track
                paint.alpha = if (isFilled) {
                    if (progress >= ((slot + 1) / 3.2f)) 255 else 40
                } else {
                    80
                }
                canvas.drawRoundRect(
                    RectF(left, top, right, top + pipH),
                    colW * 0.28f,
                    colW * 0.28f,
                    paint,
                )
            }
            paint.alpha = 255
            paint.color = if (day.isToday) primary else secondary
            paint.textSize = 10.5f * d
            paint.textAlign = Paint.Align.CENTER
            paint.typeface = if (day.isToday) {
                Typeface.create("sans-serif-medium", Typeface.NORMAL)
            } else {
                Typeface.DEFAULT
            }
            canvas.drawText(day.label, (left + right) / 2f, gridH + 14f * d, paint)
        }
    }
}
