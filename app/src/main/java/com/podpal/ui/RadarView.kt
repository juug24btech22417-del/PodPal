package com.podpal.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.SweepGradient
import android.util.AttributeSet
import androidx.core.graphics.ColorUtils
import com.podpal.R
import kotlin.math.min

/** RSSI changes pulse frequency only. Bluetooth strength cannot give a direction. */
class RadarView(context: Context, attrs: AttributeSet?) : AmbientView(context, attrs) {
    var signal: Int? = null
        set(value) {
            field = value
            invalidate()
        }
    private val logo = context.getDrawable(R.drawable.ic_stat_pod)?.mutate()?.apply {
        setTint(color(R.color.text_primary))
    }
    private val aqua = color(R.color.apple_blue)
    private val sweep = SweepGradient(0f, 0f, intArrayOf(0, 0, ColorUtils.setAlphaComponent(aqua, 100)),
        floatArrayOf(0f, .71f, 1f))

    override fun onDraw(canvas: Canvas) {
        val radius = min(width, height) * .48f
        val accent = if ((signal ?: 0) >= 66) color(R.color.apple_green) else aqua
        canvas.translate(width * .5f, height * .5f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = d
        paint.color = ColorUtils.setAlphaComponent(accent, 72)
        for (i in 1..4) canvas.drawCircle(0f, 0f, radius * i / 4, paint)
        repeat(60) {
            canvas.drawLine(0f, radius, 0f, radius * (if (it % 5 == 0) .92f else .97f), paint)
            canvas.rotate(6f)
        }
        canvas.save()
        canvas.rotate(phase * 115f)
        paint.style = Paint.Style.FILL
        paint.color = accent
        paint.shader = sweep
        canvas.drawCircle(0f, 0f, radius, paint)
        paint.shader = null
        canvas.drawLine(0f, 0f, radius, 0f, paint)
        canvas.restore()
        signal?.let {
            val t = (phase / 6.2831855f * (3 + it / 14)) % 1f
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f * d
            paint.alpha = (230 * (1 - t)).toInt()
            canvas.drawCircle(0f, 0f, radius * (.22f + t * .78f), paint)
        }
        val size = (radius * .21f).toInt()
        paint.color = color(R.color.disc)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(0f, 0f, radius * .245f, paint)
        logo?.setBounds(-size, -size, size, size)
        logo?.draw(canvas)
    }
}
