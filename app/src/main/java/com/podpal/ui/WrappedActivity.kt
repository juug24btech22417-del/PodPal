package com.podpal.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.podpal.R
import com.podpal.data.UsageTracker
import com.podpal.databinding.ActivityWrappedBinding
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.roundToInt

/** Weekly "Pod Wrapped": three swipeable summary cards, each shareable as an image. */
class WrappedActivity : AppCompatActivity() {

    private lateinit var binding: ActivityWrappedBinding
    private lateinit var usage: UsageTracker
    private var index = 0
    private val cards = mutableListOf<LinearLayout>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityWrappedBinding.inflate(layoutInflater)
        setContentView(binding.root)
        usage = UsageTracker(this)

        binding.toolbar.setNavigationOnClickListener {
            Haptics.tick(it)
            finish()
        }

        buildCards()
        renderDots()

        val gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (e1 == null) return false
                val dx = e2.x - e1.x
                if (kotlin.math.abs(dx) < 70f || kotlin.math.abs(dx) < kotlin.math.abs(e2.y - e1.y)) return false
                show(if (dx < 0) index + 1 else index - 1, forward = dx < 0)
                return true
            }
        })
        binding.cardHost.setOnTouchListener { _, event ->
            gestures.onTouchEvent(event)
            true
        }

        binding.btnWrappedNext.setOnClickListener {
            Haptics.tick(it)
            show(if (index >= cards.lastIndex) 0 else index + 1, forward = true)
        }
        binding.btnWrappedShare.setOnClickListener {
            Haptics.tick(it)
            shareCurrent()
        }
    }

    private fun buildCards() {
        val w = usage.weeklyWrapped()
        val hours = UsageTracker.formatDuration(w.totalMs)

        val cover = card(
            step = "1 / 3",
            title = "You listened for",
            hero = hours,
            lines = listOf(
                "${w.activeDays} active day${if (w.activeDays == 1) "" else "s"} this week",
                "Average ${UsageTracker.formatDuration(w.avgMs)} per day",
                if (w.bestDayMs > 0L) "Best day: ${w.bestDayLabel} · ${UsageTracker.formatDuration(w.bestDayMs)}" else "Start listening to fill this card",
            ),
            accent = R.color.apple_blue,
        )
        val session = card(
            step = "2 / 3",
            title = "Longest session",
            hero = if (w.longestSessionMs > 0L) UsageTracker.formatDuration(w.longestSessionMs) else "—",
            lines = listOf(
                "One unbroken listening run",
                "${w.connections} connection${if (w.connections == 1) "" else "s"} this week",
                "${w.activeDays} of 7 days with PodPal on",
            ),
            accent = R.color.apple_purple,
        )
        val charging = card(
            step = "3 / 3",
            title = "Charging habits",
            hero = "${w.chargeSessions} top-up${if (w.chargeSessions == 1) "" else "s"}",
            lines = listOf(
                if (w.chargeDays > 0) "Charged on ${w.chargeDays} day${if (w.chargeDays == 1) "" else "s"}" else "No charging logged yet",
                String.format(Locale.US, "%.1f top-ups per day", w.chargeSessions / 7.0),
                if (w.chargeDays > 0 && w.chargeSessions > w.chargeDays) "Some days needed more than one top-up" else "Steady charge routine",
            ),
            accent = R.color.apple_green,
        )
        cards += listOf(cover, session, charging)
        show(0, forward = true, animate = false)
    }

    private fun card(
        step: String,
        title: String,
        hero: String,
        lines: List<String>,
        accent: Int,
    ): LinearLayout {
        val primary = ContextCompat.getColor(this, R.color.text_primary)
        val secondary = ContextCompat.getColor(this, R.color.text_secondary)
        val accentColor = ContextCompat.getColor(this, accent)
        val dp = resources.displayMetrics.density
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_apple_card)
            setPadding((24 * dp).toInt(), (28 * dp).toInt(), (24 * dp).toInt(), (28 * dp).toInt())
            layoutParams = android.widget.FrameLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT,
            )
        }
        fun addText(text: String, size: Float, color: Int, bold: Boolean = false, top: Int = 0, spacing: Float = 0f) {
            root.addView(TextView(this).apply {
                this.text = text
                textSize = size
                setTextColor(color)
                gravity = Gravity.CENTER
                letterSpacing = spacing
                if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                if (top > 0) {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = (top * dp).toInt() }
                }
            })
        }
        addText("POD WRAPPED · $step", 12f, accentColor, bold = true, spacing = 0.08f)
        addText(title, 20f, secondary, top = 18)
        addText(hero, 46f, primary, bold = true, top = 10, spacing = -0.03f)
        for (line in lines) {
            addText(line, 14f, secondary, top = 10)
        }
        addText("PodPal · Last 7 days", 11f, secondary, top = 26, spacing = 0.04f)
        return root
    }

    private fun show(target: Int, forward: Boolean, animate: Boolean = true) {
        if (cards.isEmpty()) return
        val next = target.coerceIn(0, cards.lastIndex)
        index = next
        binding.cardHost.removeAllViews()
        val view = cards[index]
        binding.cardHost.addView(view)
        if (animate && motionLevel() != 0) {
            view.alpha = 0f
            view.translationX = (if (forward) 1 else -1) * 48f * resources.displayMetrics.density
            view.animate().alpha(1f).translationX(0f).setDuration(260)
                .setInterpolator(android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start()
        }
        renderDots()
    }

    private fun renderDots() {
        val active = ContextCompat.getColor(this, R.color.text_primary)
        val idle = ContextCompat.getColor(this, R.color.bar_track)
        listOf(binding.dot0, binding.dot1, binding.dot2).forEachIndexed { i, dot ->
            dot.backgroundTintList = android.content.res.ColorStateList.valueOf(if (i == index) active else idle)
        }
    }

    private fun shareCurrent() {
        val view = cards.getOrNull(index) ?: return
        if (view.width <= 0 || view.height <= 0) {
            Toast.makeText(this, "Card is not ready yet", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            // Paint the theme card background so the PNG is readable in any gallery.
            view.background?.draw(canvas) ?: canvas.drawColor(ContextCompat.getColor(this, R.color.bg))
            view.draw(canvas)
            val file = File(cacheDir, "wrapped.png")
            FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
            val uri: Uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, "My weekly Pod Wrapped")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, getString(R.string.wrapped_share)))
        } catch (e: Exception) {
            Toast.makeText(this, "Could not create the card image", Toast.LENGTH_SHORT).show()
        }
    }
}
