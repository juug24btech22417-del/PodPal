package com.podpal.ui

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.widget.FrameLayout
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

/** Weekly "Pod Wrapped": three swipeable summary cards, each shareable as an image. */
class WrappedActivity : AppCompatActivity() {

    private lateinit var binding: ActivityWrappedBinding
    private lateinit var usage: UsageTracker
    private var index = 0
    private val cards = mutableListOf<LinearLayout>()
    private var barsView: WrappedBarsView? = null
    private var ringView: WrappedRingView? = null
    private var pipsView: WrappedPipsView? = null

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

        if (intent.getBooleanExtra(EXTRA_WEEKLY_POPUP, false)) {
            binding.toolbar.title = "This week's Pod Wrapped"
        }
    }

    private val dp: Float get() = resources.displayMetrics.density

    private fun px(v: Float): Int = (v * dp).toInt()

    private fun buildCards() {
        val w = usage.weeklyWrapped()
        val hours = UsageTracker.formatDuration(w.totalMs)

        // Card 1: listening hours with 7-day bars
        val bars = WrappedBarsView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ).apply { topMargin = px(14f) }
        }
        barsView = bars
        val bestTime = if (w.bestDayMs > 0L) UsageTracker.formatDuration(w.bestDayMs) else "—"
        val cover = cardShell(
            step = "1 / 3",
            section = "LISTENING TIME",
            hero = hours,
            subtitle = "${w.activeDays} active day${if (w.activeDays == 1) "" else "s"} · Avg ${UsageTracker.formatDuration(w.avgMs)} per day",
            visual = bars,
            chips = listOf(
                "Best day" to w.bestDayLabel,
                "Best time" to bestTime,
                "Active days" to "${w.activeDays} / 7",
            ),
        )
        bars.setDays(w.days)

        // Card 2: longest session ring
        val ring = WrappedRingView(this).apply {
            layoutParams = FrameLayout.LayoutParams(px(224f), px(224f), Gravity.CENTER)
        }
        ringView = ring
        val ringBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ).apply { topMargin = px(8f) }
            addView(ring)
            addView(LinearLayout(this@WrappedActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER,
                )
                addView(TextView(this@WrappedActivity).apply {
                    text = if (w.longestSessionMs > 0L) UsageTracker.formatDuration(w.longestSessionMs) else "—"
                    textSize = 27f
                    setTextColor(ContextCompat.getColor(this@WrappedActivity, R.color.text_primary))
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    gravity = Gravity.CENTER
                })
                addView(TextView(this@WrappedActivity).apply {
                    text = if (w.longestSessionMs > 0L) "unbroken" else "no session yet"
                    textSize = 11f
                    setTextColor(ContextCompat.getColor(this@WrappedActivity, R.color.text_secondary))
                    gravity = Gravity.CENTER
                    letterSpacing = 0.04f
                })
            })
        }
        val sharePct = if (w.totalMs > 0L) ((w.longestSessionMs.toDouble() / w.totalMs) * 100.0).toInt() else 0
        ring.setFraction(if (w.totalMs > 0L) w.longestSessionMs.toFloat() / w.totalMs else 0f)
        val session = cardShell(
            step = "2 / 3",
            section = "LONGEST SESSION",
            hero = if (w.longestSessionMs > 0L) "Laser focus" else "Quiet week",
            subtitle = if (w.longestSessionMs > 0L) {
                "Your longest single listening run this week."
            } else {
                "No unbroken listening run logged yet. Keep playing without gaps and this fills in."
            },
            visual = ringBox,
            chips = listOf(
                "Share of week" to "$sharePct%",
                "Connections" to w.connections.toString(),
                "Active days" to "${w.activeDays} / 7",
            ),
        )

        // Card 3: charging habits grid
        val pips = WrappedPipsView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ).apply { topMargin = px(16f) }
        }
        pipsView = pips
        val charging = cardShell(
            step = "3 / 3",
            section = "CHARGING HABITS",
            hero = "${w.chargeSessions} top-up${if (w.chargeSessions == 1) "" else "s"}",
            subtitle = if (w.chargeDays > 0) {
                "Charged on ${w.chargeDays} day${if (w.chargeDays == 1) "" else "s"} this week."
            } else {
                "No charging logged yet. Each day shows up to three pips."
            },
            visual = pips,
            chips = listOf(
                "Charged days" to "${w.chargeDays} / 7",
                "Top-ups / day" to String.format(Locale.US, "%.1f", w.chargeSessions / 7.0),
                "Best day" to w.bestDayLabel,
            ),
        )
        pips.setDays(w.days)

        cards += listOf(cover, session, charging)
        show(0, forward = true, animate = false)
    }

    private fun cardShell(
        step: String,
        section: String,
        hero: String,
        subtitle: String,
        visual: android.view.View,
        chips: List<Pair<String, String>>,
    ): LinearLayout {
        val primary = ContextCompat.getColor(this, R.color.text_primary)
        val secondary = ContextCompat.getColor(this, R.color.text_secondary)
        val accent = ContextCompat.getColor(this, R.color.apple_blue)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_apple_card)
            setPadding(px(22f), px(22f), px(22f), px(20f))
            layoutParams = FrameLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT,
            )
        }

        // Header: pill tag + page step
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "POD WRAPPED"
            textSize = 10f
            letterSpacing = 0.12f
            setTextColor(accent)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setBackgroundResource(R.drawable.bg_apple_pill)
            setPadding(px(11f), px(5f), px(11f), px(5f))
        })
        header.addView(android.view.View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        })
        header.addView(TextView(this).apply {
            text = step
            textSize = 11f
            letterSpacing = 0.06f
            setTextColor(secondary)
        })
        root.addView(header)

        root.addView(TextView(this).apply {
            text = section
            textSize = 11f
            letterSpacing = 0.08f
            setTextColor(secondary)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = px(18f) }
        })

        root.addView(TextView(this).apply {
            text = hero
            textSize = 38f
            letterSpacing = -0.03f
            setTextColor(primary)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = px(4f) }
        })

        root.addView(TextView(this).apply {
            text = subtitle
            textSize = 13f
            setLineSpacing(px(2f).toFloat(), 1f)
            setTextColor(secondary)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = px(6f) }
        })

        root.addView(visual)

        // Stat chips
        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = px(16f)
                bottomMargin = px(4f)
            }
        }
        chips.forEachIndexed { i, (label, value) ->
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.bg_apple_pill)
                setPadding(px(8f), px(10f), px(8f), px(10f))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i > 0) marginStart = px(8f)
                }
            }
            chip.addView(TextView(this).apply {
                text = value
                textSize = 15f
                setTextColor(primary)
                gravity = Gravity.CENTER
                maxLines = 1
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
            chip.addView(TextView(this).apply {
                text = label
                textSize = 10f
                setTextColor(secondary)
                gravity = Gravity.CENTER
                maxLines = 1
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = px(2f) }
            })
            chipRow.addView(chip)
        }
        root.addView(chipRow)

        root.addView(android.view.View(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@WrappedActivity, R.color.divider))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                1,
            ).apply {
                topMargin = px(18f)
                bottomMargin = px(12f)
            }
        })

        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        footer.addView(TextView(this).apply {
            text = "PodPal"
            textSize = 12f
            letterSpacing = 0.05f
            setTextColor(primary)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        footer.addView(android.view.View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        })
        footer.addView(TextView(this).apply {
            text = "Last 7 days"
            textSize = 11f
            letterSpacing = 0.04f
            setTextColor(secondary)
        })
        root.addView(footer)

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
            view.translationX = (if (forward) 1 else -1) * 56f * dp
            view.scaleX = 0.97f
            view.scaleY = 0.97f
            view.animate().alpha(1f).translationX(0f).scaleX(1f).scaleY(1f).setDuration(300)
                .setInterpolator(android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start()
        }
        renderDots()
    }

    private fun renderDots() {
        val active = ContextCompat.getColor(this, R.color.text_primary)
        val idle = ContextCompat.getColor(this, R.color.bar_track)
        listOf(binding.dot0, binding.dot1, binding.dot2).forEachIndexed { i, dot ->
            dot.backgroundTintList = ColorStateList.valueOf(if (i == index) active else idle)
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

    companion object {
        const val EXTRA_WEEKLY_POPUP = "weekly_wrapped_popup"
    }
}
