package com.podpal.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.PowerManager
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.TextView
import androidx.core.view.children
import com.podpal.R
import com.podpal.data.Prefs
import kotlin.math.min
import kotlin.math.roundToInt

private const val TURN = 6.2831855f
private val settle = PathInterpolator(.18f, .88f, .24f, 1f)

internal fun Context.motionLevel(): Int = when {
    !ValueAnimator.areAnimatorsEnabled() -> 0
    getSystemService(PowerManager::class.java).isPowerSaveMode -> min(1, Prefs(this).motion)
    else -> Prefs(this).motion
}

internal fun View.reveal(delay: Long = 0, distance: Float = 22f) {
    if (context.motionLevel() == 0) return
    alpha = 0f
    translationY = distance * resources.displayMetrics.density
    animate().alpha(1f).translationY(0f).setStartDelay(delay)
        .setDuration(560).setInterpolator(settle).start()
}

internal fun ViewGroup.revealSections() {
    children.forEachIndexed { i, view -> view.reveal(min(i, 7) * 42L) }
}

internal fun View.launchPod(side: Int) {
    val level = context.motionLevel()
    if (level == 0) return
    val density = resources.displayMetrics.density
    alpha = 0f
    translationY = density * if (level == 2) 54f else 12f
    translationX = -side * density * if (level == 2) 36f else 0f
    rotation = -side * if (level == 2) 48f else 8f
    scaleX = if (level == 2) .38f else .85f
    scaleY = scaleX
    animate().translationY(0f).translationX(0f).alpha(1f).rotation(0f)
        .scaleX(1f).scaleY(1f).setStartDelay(if (side == 1) 165L else 85L)
        .setDuration(720).setInterpolator(PathInterpolator(.17f, .95f, .28f, 1.13f)).start()
}

/** Decorative motion is confined to the visible, focused activity. */
abstract class AmbientView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    protected val d = resources.displayMetrics.density
    protected val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    protected var phase = 0f
    protected fun color(id: Int) = context.getColor(id)
    private var visible = false
    private val loop = ValueAnimator.ofFloat(0f, TURN).apply {
        duration = 8400
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    protected open fun shouldAnimate(): Boolean = true

    protected fun sync() {
        if (visible && hasWindowFocus() && context.motionLevel() == 2 && shouldAnimate()) {
            if (!loop.isStarted) loop.start()
        } else {
            loop.cancel()
            phase = 0f
            invalidate()
        }
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        visible = isVisible
        sync()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        sync()
    }

    override fun onDetachedFromWindow() {
        loop.cancel()
        super.onDetachedFromWindow()
    }
}

/** The text and ring share one animated value. */
class ChargeMeter(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private var target: Int? = null
    private var charging = false
    private var progress = 0f
    private var fill: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun show(percent: Int?, powered: Boolean, label: TextView) {
        val value = percent?.coerceIn(0, 100)
        if (charging != powered) {
            charging = powered
            invalidate()
        }
        if (target == value && label.text.isNotEmpty()) return
        target = value
        fill?.cancel()
        fun display(p: Float) {
            progress = p
            val next = if (value == null) context.getString(R.string.unknown_battery) else p.roundToInt().toString()
            if (label.text.toString() != next) {
                label.text = next
                label.contentDescription = if (value != null) "$value%" else next
            }
            invalidate()
        }
        if (value == null || context.motionLevel() == 0) {
            display(value?.toFloat() ?: 0f)
            return
        }
        display(progress)
        fill = ValueAnimator.ofFloat(progress, value.toFloat()).apply {
            if (progress == 0f) {
                startDelay = when (id) {
                    R.id.pbRightBattery -> 230L
                    R.id.pbCaseBattery -> 310L
                    else -> 150L
                }
            }
            duration = if (progress == 0f) 1100 else 460
            interpolator = settle
            addUpdateListener { display(it.animatedValue as Float) }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val diameter = min(width, height).toFloat()
        val stroke = diameter * .108f
        val radius = (diameter - stroke) * .5f
        val x = width * .5f
        val y = height * .5f
        paint.strokeWidth = stroke
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = context.getColor(R.color.ring_track)
        canvas.drawCircle(x, y, radius, paint)
        if (progress <= 0) return
        paint.color = context.getColor(when {
            !charging && (target ?: 100) <= 10 -> R.color.apple_red
            else -> R.color.apple_green
        })
        canvas.drawArc(x - radius, y - radius, x + radius, y + radius, -90f, progress * 3.6f, false, paint)
    }

    override fun onDetachedFromWindow() {
        fill?.cancel()
        super.onDetachedFromWindow()
    }
}
