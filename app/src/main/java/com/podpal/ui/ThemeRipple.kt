package com.podpal.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.hypot

/**
 * Circular theme swap: keeps a picture of the old screen, then lets the new
 * screen show through a growing circle from the finger. The UI stays readable
 * the whole time instead of being covered by a solid colour.
 */
object ThemeRipple {

    private const val MAX_AGE_MS = 3_000L

    private class Pending(val bitmap: Bitmap, val x: Float, val y: Float, val at: Long)

    private var pending: Pending? = null

    fun hasPending(): Boolean {
        val p = pending ?: return false
        if (System.currentTimeMillis() - p.at > MAX_AGE_MS) {
            p.bitmap.recycle()
            pending = null
            return false
        }
        return true
    }

    /** Takes a picture of the current (old theme) screen and the touch point. */
    fun capture(root: View, cx: Float, cy: Float) {
        if (root.width <= 0 || root.height <= 0) return
        try {
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            root.draw(canvas)
            pending?.bitmap?.recycle()
            pending = Pending(bitmap, cx, cy, System.currentTimeMillis())
        } catch (_: Exception) {
            pending = null
        }
    }

    /** Runs the reveal in the recreated activity, then removes the old picture. */
    fun play(activity: AppCompatActivity) {
        val p = pending ?: return
        pending = null
        val decor = activity.window.decorView as? ViewGroup
        if (decor == null || activity.motionLevel() == 0) {
            p.bitmap.recycle()
            return
        }
        val overlay = RevealOverlay(activity, p.bitmap, p.x, p.y)
        decor.addView(
            overlay,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        overlay.post {
            val w = overlay.width.coerceAtLeast(1)
            val h = overlay.height.coerceAtLeast(1)
            val x = p.x.coerceIn(0f, w.toFloat())
            val y = p.y.coerceIn(0f, h.toFloat())
            val maxR = hypot(
                maxOf(x, w - x).toDouble(),
                maxOf(y, h - y).toDouble(),
            ).toFloat()
            val anim = ValueAnimator.ofFloat(0f, maxR).apply {
                duration = 900L
                interpolator = PathInterpolator(0.3f, 0f, 0.2f, 1f)
            }
            overlay.cx = x
            overlay.cy = y
            anim.addUpdateListener {
                overlay.radius = it.animatedValue as Float
                overlay.invalidate()
            }
            anim.addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (overlay.parent === decor) decor.removeView(overlay)
                    p.bitmap.recycle()
                }
            })
            anim.start()
        }
    }

    private class RevealOverlay(
        context: Context,
        private val bitmap: Bitmap,
        cx: Float,
        cy: Float,
    ) : View(context) {
        var cx = cx
        var cy = cy
        var radius = 0f
        private val path = Path()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val dest = RectF()

        override fun onDraw(canvas: Canvas) {
            if (bitmap.isRecycled) return
            val sx = width / bitmap.width.toFloat()
            val sy = height / bitmap.height.toFloat()
            path.reset()
            path.addCircle(cx * sx, cy * sy, radius, Path.Direction.CW)
            dest.set(0f, 0f, width.toFloat(), height.toFloat())
            val save = canvas.save()
            // Cut the growing circle out of the old screen, showing the new theme through it.
            canvas.clipOutPath(path)
            canvas.drawBitmap(bitmap, null, dest, paint)
            canvas.restoreToCount(save)
        }
    }
}
