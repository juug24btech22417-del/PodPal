package com.podpal.ui

import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.podpal.R
import com.podpal.service.PodMonitorService

/** App-styled sleep timer picker. Matches PodPal cards and colours in both themes. */
object SleepSheet {

    private val options = listOf(15, 30, 45, 60)

    fun show(activity: AppCompatActivity) {
        val sheet = BottomSheetDialog(activity)
        val view = activity.layoutInflater.inflate(R.layout.dialog_sleep_sheet, null)
        sheet.setContentView(view)

        val subtitle = view.findViewById<TextView>(R.id.tvSleepSubtitle)
        val container = view.findViewById<LinearLayout>(R.id.sleepOptions)
        val cancel = view.findViewById<MaterialButton>(R.id.btnSleepCancel)
        val input = view.findViewById<android.widget.EditText>(R.id.inputSleepMinutes)
        val customSet = view.findViewById<MaterialButton>(R.id.btnSleepCustomSet)
        val density = activity.resources.displayMetrics.density
        val padH = (14 * density).toInt()
        val padV = (12 * density).toInt()
        val gap = (8 * density).toInt()

        fun remainingText(ms: Long): String {
            val totalSec = (ms / 1000L).coerceAtLeast(0L)
            val h = totalSec / 3600
            val m = (totalSec % 3600) / 60
            val s = totalSec % 60
            return if (h > 0) "${h}h ${m}m left" else "${m}m ${s}s left"
        }

        fun refreshRemaining() {
            val remaining = PodMonitorService.sleepRemainingMs.value
            subtitle.text = if (remaining != null) {
                "Playback will fade out and pause. ${remainingText(remaining)}."
            } else {
                activity.getString(R.string.sleep_subtitle)
            }
        }
        refreshRemaining()

        fun addRow(label: String, onClick: () -> Unit) {
            val row = TextView(activity).apply {
                text = label
                textSize = 14.5f
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(ContextCompat.getColor(activity, R.color.text_primary))
                setBackgroundResource(R.drawable.bg_apple_card)
                backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.apple_pill_bg))
                setPadding(padH, padV, padH, padV)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = gap }
                setOnClickListener {
                    Haptics.tap(it)
                    onClick()
                    sheet.dismiss()
                }
            }
            container.addView(row)
        }

        options.forEach { minutes ->
            addRow("$minutes minutes") {
                if (!PodMonitorService.setSleepTimer(activity, minutes)) {
                    android.widget.Toast.makeText(activity, "Start monitoring first", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
        addRow("Turn off timer") {
            PodMonitorService.setSleepTimer(activity, 0)
        }

        fun applyCustom() {
            val minutes = input.text?.toString()?.trim()?.toIntOrNull()
            if (minutes == null || minutes < 1 || minutes > 720) {
                android.widget.Toast.makeText(activity, "Enter 1 to 720 minutes", android.widget.Toast.LENGTH_SHORT).show()
                return
            }
            if (!PodMonitorService.setSleepTimer(activity, minutes)) {
                android.widget.Toast.makeText(activity, "Start monitoring first", android.widget.Toast.LENGTH_SHORT).show()
                return
            }
            sheet.dismiss()
        }
        customSet.setOnClickListener {
            Haptics.tap(it)
            applyCustom()
        }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                applyCustom()
                true
            } else {
                false
            }
        }

        cancel.setOnClickListener {
            Haptics.tap(it)
            sheet.dismiss()
        }

        sheet.setOnShowListener {
            val remaining = PodMonitorService.sleepRemainingMs.value
            if (remaining != null) {
                refreshRemaining()
            }
        }
        sheet.show()
    }
}
