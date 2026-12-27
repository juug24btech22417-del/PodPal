package com.podpal.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.graphics.ColorUtils
import com.podpal.R
import com.podpal.core.AncMode
import com.podpal.core.PodColors
import com.podpal.core.PodModel
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/**
 * A draggable product viewer. The artwork moves independently of the real lid and audio state.
 *
 * Each pod has its own position (0 = out of the case, 1 = inside the case). Manual tap/slide
 * moves both together. Real ear changes move one pod: out of ear -> into case, in ear -> out.
 */
class ProductStage(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {
    private val d = resources.displayMetrics.density
    private val leftPod by lazy { findViewById<ImageView>(R.id.ivLeftPod) }
    private val rightPod by lazy { findViewById<ImageView>(R.id.ivRightPod) }
    private val case by lazy { findViewById<ImageView>(R.id.ivCase) }
    private val headset by lazy { findViewById<ImageView>(R.id.ivSinglePod) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val light = RadialGradient(0f, 0f, 1f,
        ColorUtils.setAlphaComponent(context.getColor(R.color.text_primary), 47),
        Color.TRANSPARENT, Shader.TileMode.CLAMP)
    private val shadow = RadialGradient(0f, 0f, 1f, ColorUtils.setAlphaComponent(context.getColor(R.color.text_primary), 42), 0, Shader.TileMode.CLAMP)
    private var phase = 0f
    private var leftT = 0f
    private var rightT = 0f
    private var spread = 0f
    private val docked: Boolean get() = leftT > .5f && rightT > .5f
    private val position: Float get() = maxOf(leftT, rightT)
    private var moveLeft: ValueAnimator? = null
    private var moveRight: ValueAnimator? = null
    private var impulse: ValueAnimator? = null
    private var active = false
    private val drift = ValueAnimator.ofFloat(0f, 6.2831855f).apply {
        interpolator = LinearInterpolator()
        repeatCount = ValueAnimator.INFINITE
        duration = 6200
        addUpdateListener {
            phase = it.animatedValue as Float
            pose()
        }
    }

    private var lastModelId: Int? = null
    private var lastColor: Int? = null
    private var classic = false

    fun configure(model: PodModel?, color: Int = -1) {
        if (model?.id == lastModelId && lastColor == color) return
        cancelMoves()
        leftT = 0f
        rightT = 0f
        lastModelId = model?.id
        lastColor = color
        val single = model?.isSingleHeadset == true
        classic = ProductArt.classic(model)
        if (single) {
            headset.setImageResource(ProductArt.headset(model))
            PodColors.applyHeadsetTint(headset, model, color)
        } else {
            ProductArt.pair(model, leftPod, rightPod, case)
        }
        headset.visibility = if (single) VISIBLE else GONE
        val dual = if (single) GONE else VISIBLE
        case.visibility = dual
        leftPod.visibility = dual
        rightPod.visibility = dual
        isClickable = !single
        isFocusable = !single
        contentDescription = if (single) null else context.getString(if (docked) R.string.view_pair else R.string.view_case)
        if (isLaidOut) pose()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        pose()
    }

    fun present(onEnd: (() -> Unit)? = null) {
        if (headset.visibility == VISIBLE) {
            headset.launchPod(0)
            return
        }
        if (context.motionLevel() != 2) {
            onEnd?.invoke()
            return
        }
        leftT = 1f
        rightT = 1f
        settle(false, true, onEnd)
    }

    /**
     * Follow the real ear sensors for each pod on its own.
     * A bud taken out of the ear goes into the case; a bud put back in the ear comes out.
     */
    fun setInEar(leftInEar: Boolean, rightInEar: Boolean) {
        if (headset.visibility == VISIBLE || !isLaidOut) return
        animatePod(isLeft = true, dest = if (leftInEar) 0f else 1f)
        animatePod(isLeft = false, dest = if (rightInEar) 0f else 1f)
    }

    /** Crossing the case rim changes which part of the earbud is occluded. */
    private fun pose() {
        if (width <= 0) return
        val driftY = sin(phase) * d * 2.4f
        val unit = min(width / 365f, d)
        if (headset.visibility == VISIBLE) {
            headset.translationY = driftY
            headset.rotation = sin(phase) * 3f
            headset.rotationY = sin(phase) * 12f + spread * 23f
        } else {
            val caseT = maxOf(leftT, rightT)
            val split = abs(leftT - rightT)
            // When one bud stays in the case, slide the case to that side so the worn bud
            // sits clear on the other side instead of overlapping the open case.
            val dockedSide = rightT - leftT
            val caseShiftU = dockedSide * 76f
            fun place(pod: View, side: Int, t: Float) {
                // Stagger the release, lift past the rim, then arc apart and settle upright.
                val lift = sin(t * Math.PI).toFloat()
                val flight = t + side * .07f * lift
                val arc = sin(flight * Math.PI).toFloat()
                val distance = (if (classic) 34f else 43f) + spread * 7f
                val clear = split * (1f - t) * 33f
                pod.translationX = (side * ((1f - flight) * distance + 38f * flight + arc * 17f + clear) + caseShiftU * flight) * unit
                pod.translationY = -6f * d + side * driftY * (1 - flight) - arc * 46f * unit
                pod.rotation = 17f * arc + spread * 6f
                val size = (1f - flight * .24f) * unit / d
                pod.alpha = if (classic) ((1f - t) * 3f).coerceIn(0f, 1f) else 1f
                pod.scaleX = size
                pod.scaleY = size
            }
            place(leftPod, -1, leftT)
            place(rightPod, 1, rightT)
            case.scaleX = unit / d
            case.scaleY = unit / d
            case.translationX = caseShiftU * unit
            case.translationY = (1f - caseT) * height * .72f + 6f * d
            case.alpha = (caseT * 2.4f).coerceIn(0f, 1f)
        }
        invalidate()
    }

    private fun ellipse(c: Canvas, x: Float, y: Float, rx: Float, ry: Float, shader: Shader, opacity: Int) {
        c.save()
        c.translate(x, y)
        c.scale(rx, ry)
        paint.shader = shader
        paint.alpha = opacity
        c.drawCircle(0f, 0f, 1f, paint)
        paint.shader = null
        c.restore()
    }

    override fun dispatchDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val single = headset.visibility == VISIBLE
        if (single) ellipse(canvas, cx, cy, width * .42f, cy, light, 98)
        if (single) {
            ellipse(canvas, cx, height - 14 * d, 98 * d, 9 * d, shadow, 145)
        } else {
            val caseT = maxOf(leftT, rightT)
            val caseHidden = ((1f - caseT) * 128).toInt().coerceIn(0, 128)
            fun castShadow(pod: View, t: Float) {
                val opacity = ((1f - t) * 128).toInt().coerceIn(0, 128)
                ellipse(canvas, cx + pod.translationX, cy + 60 * d, 33 * d, 5 * d, shadow, opacity)
            }
            castShadow(leftPod, leftT)
            castShadow(rightPod, rightT)
            ellipse(canvas, cx + case.translationX, height - 39 * d, 95 * d, 12 * d, shadow, 130 - caseHidden)
        }
        super.dispatchDraw(canvas)
        if (single) return
        if (case.alpha > 0f && !classic) {
            // Redraw only the front wall above the stems, using the same model-specific artwork.
            canvas.save()
            canvas.translate(case.left.toFloat(), case.top.toFloat())
            canvas.concat(case.matrix)
            canvas.clipRect(0f, case.height * .53f, case.width.toFloat(), case.height.toFloat())
            case.draw(canvas)
            canvas.restore()
        }
        val progress = ((leftT + rightT) / 2f).coerceIn(0f, 1f)
        val y = height - d * 9f
        val strength = sin(progress * Math.PI).toFloat()
        paint.color = context.getColor(R.color.ring_track)
        paint.alpha = (strength * 170).toInt()
        canvas.drawRoundRect(cx - 17*d, y, cx + 17*d, y + 3*d, 2*d, 2*d, paint)
        paint.color = context.getColor(R.color.text_primary)
        paint.alpha = (strength * 230).toInt()
        val x = cx - 17*d + progress * 17*d
        canvas.drawRoundRect(x, y, x + 17*d, y + 3*d, 2*d, 2*d, paint)
    }

    private fun cancelMoves() {
        moveLeft?.cancel()
        moveRight?.cancel()
        moveLeft = null
        moveRight = null
    }

    /** Move both buds together (tap, slide and app-open presentation). */
    private fun settle(toCase: Boolean, opening: Boolean = false, onEnd: (() -> Unit)? = null) {
        cancelMoves()
        contentDescription = context.getString(if (toCase) R.string.view_pair else R.string.view_case)
        val dest = if (toCase) 1f else 0f
        val motion = context.motionLevel()
        if (motion == 0) {
            leftT = dest
            rightT = dest
            pose()
            onEnd?.invoke()
            return
        }
        val delay = if (opening) 250L else 0L
        val animDuration = if (motion == 2) 940L else 370L
        val animInterpolator = PathInterpolator(.24f, .05f, .18f, if (motion == 2) 1.07f else 1f)

        fun animate(isLeft: Boolean, from: Float): ValueAnimator =
            ValueAnimator.ofFloat(from, dest).apply {
                startDelay = delay
                duration = animDuration
                interpolator = animInterpolator
                addUpdateListener {
                    val v = it.animatedValue as Float
                    if (isLeft) leftT = v else rightT = v
                    pose()
                }
                if (isLeft && onEnd != null) {
                    var cancelled = false
                    addListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationCancel(animation: Animator) {
                            cancelled = true
                        }
                        override fun onAnimationEnd(animation: Animator) {
                            if (!cancelled) onEnd()
                        }
                    })
                }
                start()
            }

        moveLeft = animate(true, leftT)
        moveRight = animate(false, rightT)
    }

    /** Move one bud between its "out" and "in case" positions. */
    private fun animatePod(isLeft: Boolean, dest: Float) {
        val current = if (isLeft) leftT else rightT
        if (abs(current - dest) < 0.002f) return
        if (isLeft) moveLeft?.cancel() else moveRight?.cancel()
        contentDescription = context.getString(if (docked) R.string.view_pair else R.string.view_case)
        val motion = context.motionLevel()
        if (motion == 0) {
            if (isLeft) leftT = dest else rightT = dest
            pose()
            return
        }
        val animDuration = if (motion == 2) 940L else 370L
        val animInterpolator = PathInterpolator(.24f, .05f, .18f, if (motion == 2) 1.07f else 1f)
        val anim = ValueAnimator.ofFloat(current, dest).apply {
            duration = animDuration
            interpolator = animInterpolator
            addUpdateListener {
                val v = it.animatedValue as Float
                if (isLeft) leftT = v else rightT = v
                pose()
            }
            start()
        }
        if (isLeft) moveLeft = anim else moveRight = anim
    }

    fun react(mode: AncMode) {
        if (!isLaidOut || context.motionLevel() == 0 || docked) return
        impulse?.cancel()
        val push = when (mode) {
            AncMode.NOISE_CANCELLATION -> -.95f
            AncMode.OFF -> .32f
            else -> 1f
        }
        impulse = ValueAnimator.ofFloat(spread, push, -.2f * push, 0f).apply {
            duration = 720
            addUpdateListener { spread = it.animatedValue as Float; pose() }
            start()
        }
    }

    private var startX = 0f
    private var startLeft = 0f
    private var startRight = 0f
    private var dragging = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isClickable) return false
        val dx = event.x - startX
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelMoves()
                startX = event.x
                startLeft = leftT
                startRight = rightT
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(dx) > slop) dragging = true
                if (dragging) {
                    parent.requestDisallowInterceptTouchEvent(true)
                    val shift = -dx / (width * .54f)
                    leftT = (startLeft + shift).coerceIn(0f, 1f)
                    rightT = (startRight + shift).coerceIn(0f, 1f)
                    pose()
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!dragging) return performClick()
                val target = if (abs(dx) > width * .15f) dx < 0f else position > .5f
                if (docked != target) Haptics.tick(this)
                settle(target)
            }
            MotionEvent.ACTION_CANCEL -> settle(docked)
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        Haptics.tap(this)
        settle(!docked)
        return true
    }

    private fun sync() {
        if (active && hasWindowFocus() && context.motionLevel() == 2) {
            if (!drift.isStarted) drift.start()
        } else {
            drift.cancel()
            phase = 0f
            pose()
        }
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        active = isVisible
        sync()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        sync()
    }

    override fun onDetachedFromWindow() {
        drift.cancel()
        cancelMoves()
        impulse?.cancel()
        super.onDetachedFromWindow()
    }
}
