package com.podpal.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.podpal.R
import com.podpal.data.UsageTracker

/**
 * Ten thin rounded bars, one per day, as used by the 10-day health card.
 *
 * Height is proportional to listening time. Empty days keep a short track stub
 * so the reader still sees the day exists. Today's bar is drawn in full colour.
 */
class DailyBarsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private var bars: List<UsageTracker.HealthBar> = emptyList()
    private var selectedIndex: Int = -1
    var onBarSelected: ((UsageTracker.HealthBar) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val barRect = RectF()

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(9.5f)
        textAlign = Paint.Align.CENTER
    }
    private val todayLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(9.5f)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(12f)
        textAlign = Paint.Align.CENTER
    }

    private var rise = 1.45f
    private var animator: android.animation.ValueAnimator? = null

    override fun onDetachedFromWindow() {
        animator?.cancel()
        rise = 1.45f
        super.onDetachedFromWindow()
    }

    fun setBars(newBars: List<UsageTracker.HealthBar>) {
        if (newBars == bars) return
        if (bars.isEmpty() && newBars.any { it.ms > 0 } && context.motionLevel() > 0) {
            animator = android.animation.ValueAnimator.ofFloat(0f, 1.45f).apply {
                duration = 900
                addUpdateListener {
                    rise = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
        bars = newBars
        if (selectedIndex !in bars.indices) selectedIndex = -1
        invalidate()
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        if (bars.isEmpty() || width <= 0) return super.onTouchEvent(event)
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> return true
            android.view.MotionEvent.ACTION_UP -> {
                val slot = width.toFloat() / bars.size
                val idx = (event.x / slot).toInt().coerceIn(0, bars.lastIndex)
                selectedIndex = idx
                Haptics.tick(this)
                onBarSelected?.invoke(bars[idx])
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (bars.isEmpty()) return

        val blue = ContextCompat.getColor(context, R.color.apple_blue)
        val track = ContextCompat.getColor(context, R.color.bar_track)
        val labelColor = ContextCompat.getColor(context, R.color.text_tertiary)
        val todayColor = ContextCompat.getColor(context, R.color.text_primary)
        val hintColor = ContextCompat.getColor(context, R.color.text_secondary)

        val labelHeight = dp(16f)
        val top = dp(4f)
        val bottom = height.toFloat() - labelHeight
        if (bottom <= top) return

        val slot = width.toFloat() / bars.size
        val barWidth = (slot * 0.42f).coerceAtMost(dp(16f))

        // A quiet scale floor keeps a short listening day visible.
        val maxMs = bars.maxOf { it.ms }.coerceAtLeast(MIN_FLOOR_MS)
        val hasAny = bars.any { it.ms > 0L }

        trackPaint.color = track
        labelPaint.color = labelColor
        todayLabelPaint.color = todayColor

        for ((index, bar) in bars.withIndex()) {
            val centerX = slot * index + slot / 2f
            val isToday = index == bars.lastIndex
            // Subtle full-height capsule track behind each day (Apple Screen Time style)
            barRect.set(
                centerX - barWidth / 2f,
                top,
                centerX + barWidth / 2f,
                bottom,
            )
            trackPaint.alpha = 90
            canvas.drawRoundRect(barRect, barWidth / 2f, barWidth / 2f, trackPaint)
            trackPaint.alpha = 255

            if (bar.ms > 0L) {
                val ratio = (bar.ms.toFloat() / maxMs).coerceIn(0.08f, 1f)
                val barHeight = ((bottom - top) * ratio * (rise - index * .045f).coerceIn(0f, 1f)).coerceAtLeast(barWidth)
                barPaint.color = blue
                barPaint.alpha = when {
                    selectedIndex == index -> 255
                    selectedIndex >= 0 -> 105
                    isToday -> 255
                    else -> 165
                }
                barRect.set(
                    centerX - barWidth / 2f,
                    bottom - barHeight,
                    centerX + barWidth / 2f,
                    bottom,
                )
                canvas.drawRoundRect(barRect, barWidth / 2f, barWidth / 2f, barPaint)
                barPaint.alpha = 255
            }

            val paint = if (selectedIndex == index || (selectedIndex < 0 && bar.isToday)) todayLabelPaint else labelPaint
            canvas.drawText(bar.label, centerX, height - dp(2f), paint)
        }

        if (!hasAny) {
            emptyPaint.color = hintColor
            canvas.drawText(
                context.getString(R.string.health_no_data),
                width / 2f,
                (top + bottom) / 2f,
                emptyPaint,
            )
        }
    }

    private fun dp(value: Float): Float = value * density

    private companion object {
        /** 20 minutes: below this, bars would be invisible slivers. */
        const val MIN_FLOOR_MS = 20 * 60 * 1000L
    }
}
