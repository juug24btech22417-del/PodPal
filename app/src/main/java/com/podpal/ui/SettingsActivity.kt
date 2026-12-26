package com.podpal.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.podpal.R
import com.podpal.core.AapClient
import com.podpal.core.PodModels
import com.podpal.data.Prefs
import com.podpal.databinding.ActivitySettingsBinding
import com.podpal.service.PodMonitorService
import com.podpal.ui.widget.PodWidgetProvider

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: Prefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.sections.revealSections()
        prefs = Prefs(this)
        if (ThemeRipple.hasPending()) {
            binding.root.post { ThemeRipple.play(this) }
        }

        binding.toolbar.setNavigationOnClickListener {
            Haptics.tick(it)
            finish()
        }

        binding.switchAutoPause.isChecked = prefs.autoPause
        binding.switchSmartAutoAnc.isChecked = prefs.smartAutoAnc
        binding.switchAutoAncOneBud.isChecked = prefs.autoAncOneBudOut
        binding.switchAutoAncCall.isChecked = prefs.autoAncOnCall
        binding.switchAutoAncLowBat.isChecked = prefs.autoAncLowBatteryOff
        binding.smartAutoAncOptions.visibility = if (prefs.smartAutoAnc) android.view.View.VISIBLE else android.view.View.GONE
        binding.switchSmartBattery.isChecked = prefs.smartBattery
        binding.switchStemAssistant.isChecked = prefs.stemAssistant
        binding.switchPopup.isChecked = prefs.casePopup
        binding.switchLowBattery.isChecked = prefs.lowBatteryAlert
        binding.switchCaseFull.isChecked = prefs.caseFullAlert
        binding.switchSpeakInsert.isChecked = prefs.speakOnInsert
        binding.switchSpeakLow.isChecked = prefs.speakLowBattery

        binding.switchAutoPause.setOnCheckedChangeListener { v, checked ->
            prefs.autoPause = checked
            Haptics.tick(v)
        }
        binding.switchSmartAutoAnc.setOnCheckedChangeListener { v, checked ->
            prefs.smartAutoAnc = checked
            binding.smartAutoAncOptions.visibility = if (checked) android.view.View.VISIBLE else android.view.View.GONE
            if (checked) {
                binding.smartAutoAncOptions.alpha = 0f
                binding.smartAutoAncOptions.animate().alpha(1f).setDuration(220).start()
            }
            Haptics.tick(v)
        }
        binding.switchAutoAncOneBud.setOnCheckedChangeListener { v, checked ->
            prefs.autoAncOneBudOut = checked
            Haptics.tick(v)
        }
        binding.switchAutoAncCall.setOnCheckedChangeListener { v, checked ->
            prefs.autoAncOnCall = checked
            Haptics.tick(v)
        }
        binding.switchAutoAncLowBat.setOnCheckedChangeListener { v, checked ->
            prefs.autoAncLowBatteryOff = checked
            Haptics.tick(v)
        }
        binding.switchSmartBattery.setOnCheckedChangeListener { v, checked ->
            prefs.smartBattery = checked
            Haptics.tick(v)
        }
        binding.switchStemAssistant.setOnCheckedChangeListener { v, checked ->
            prefs.stemAssistant = checked
            PodMonitorService.syncStemConfig()
            Haptics.tick(v)
        }
        binding.rowStemGesture.setOnClickListener { Haptics.tick(it); pickStemGesture() }
        binding.switchPopup.setOnCheckedChangeListener { v, checked ->
            prefs.casePopup = checked
            Haptics.tick(v)
        }
        binding.switchLowBattery.setOnCheckedChangeListener { v, checked ->
            prefs.lowBatteryAlert = checked
            Haptics.tick(v)
        }
        binding.sliderLowBatteryThreshold.value = prefs.lowBatteryThreshold.toFloat()
        binding.sliderLowBatteryThreshold.addOnChangeListener { slider, value, fromUser ->
            if (fromUser) {
                prefs.lowBatteryThreshold = value.toInt()
                refreshThresholdSummary()
                Haptics.tick(slider)
            }
        }
        binding.sliderLowBatteryThreshold.addOnSliderTouchListener(
            object : com.google.android.material.slider.Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: com.google.android.material.slider.Slider) {
                    Haptics.tick(slider)
                }
                override fun onStopTrackingTouch(slider: com.google.android.material.slider.Slider) {
                    Haptics.tap(slider)
                    PodMonitorService.recheckAlerts()
                }
            },
        )
        binding.switchCaseFull.setOnCheckedChangeListener { v, checked ->
            prefs.caseFullAlert = checked
            Haptics.tick(v)
        }
        binding.switchSpeakInsert.setOnCheckedChangeListener { v, checked ->
            prefs.speakOnInsert = checked
            Haptics.tick(v)
        }
        binding.switchSpeakLow.setOnCheckedChangeListener { v, checked ->
            prefs.speakLowBattery = checked
            Haptics.tick(v)
        }

        binding.rowName.setOnClickListener { Haptics.tick(it); editName() }
        binding.rowModel.setOnClickListener { Haptics.tick(it); pickModel() }
        binding.rowAbout.setOnClickListener {
            Haptics.tap(it)
            startActivity(Intent(this, AboutPodsActivity::class.java))
        }
        binding.rowClearLocation.setOnClickListener {
            Haptics.tick(it)
            confirmClearLocations()
        }
        binding.rowPreviewPopup.setOnClickListener {
            Haptics.tap(it)
            startActivity(Intent(this, PopupActivity::class.java))
        }
        binding.rowOverlay.setOnClickListener { Haptics.tick(it); openOverlaySettings() }
        binding.rowBattery.setOnClickListener { Haptics.tick(it); openBatterySettings() }
        binding.rowSound.setOnClickListener {
            Haptics.tick(it)
            startActivity(Intent(Settings.ACTION_SOUND_SETTINGS))
        }

        val styles = listOf(binding.motionMinimal, binding.motionSmooth, binding.motionCinematic)
        fun renderMotion() {
            styles.forEachIndexed { index, label ->
                val selected = prefs.motion == index
                label.isSelected = selected
                label.setBackgroundResource(if (selected) R.drawable.bg_apple_segment_selected else 0)
                label.setTextColor(getColor(if (selected) R.color.text_primary else R.color.text_secondary))
            }
        }
        renderMotion()
        styles.forEachIndexed { index, label ->
            label.setOnClickListener {
                Haptics.tick(it)
                prefs.motion = index
                renderMotion()
                label.reveal(0, 5f)
            }
        }
        attachThemePicker(binding.tvThemeSystem, Appearance.SYSTEM)
        attachThemePicker(binding.tvThemeLight, Appearance.LIGHT)
        attachThemePicker(binding.tvThemeDark, Appearance.DARK)
    }

    private var lastTouchX = 0f
    private var lastTouchY = 0f

    private fun attachThemePicker(view: android.view.View, mode: Int) {
        view.setOnTouchListener { _, event ->
            if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                lastTouchX = event.rawX
                lastTouchY = event.rawY
            }
            false
        }
        view.setOnClickListener { v ->
            Haptics.tick(v)
            selectTheme(mode, v)
        }
    }

    /** Theme change spreads as a circle from the finger, then applies the new mode. */
    private fun selectTheme(mode: Int, source: android.view.View? = null) {
        if (prefs.themeMode == mode) return
        val root = window.decorView as? android.view.ViewGroup
        if (root == null || motionLevel() == 0) {
            applyTheme(mode)
            return
        }
        val loc = IntArray(2)
        root.getLocationOnScreen(loc)
        val fallbackX = source?.let { v ->
            val p = IntArray(2)
            v.getLocationOnScreen(p)
            p[0] + v.width / 2f
        } ?: (loc[0] + root.width / 2f)
        val fallbackY = source?.let { v ->
            val p = IntArray(2)
            v.getLocationOnScreen(p)
            p[1] + v.height / 2f
        } ?: (loc[1] + root.height / 2f)
        val touchX = if (lastTouchX > 0f) lastTouchX else fallbackX
        val touchY = if (lastTouchY > 0f) lastTouchY else fallbackY
        val cx = (touchX - loc[0]).coerceIn(0f, root.width.toFloat())
        val cy = (touchY - loc[1]).coerceIn(0f, root.height.toFloat())
        // Save the old screen first; the recreated activity reveals the new one in a circle.
        ThemeRipple.capture(root, cx, cy)
        applyTheme(mode)
    }

    private fun applyTheme(mode: Int) {
        prefs.themeMode = mode
        renderTheme()
        Appearance.apply(this, prefs)
        PodWidgetProvider.refreshAll(this)
    }

    private fun renderTheme() {
        val primary = ContextCompat.getColor(this, R.color.text_primary)
        val secondary = ContextCompat.getColor(this, R.color.text_secondary)
        val current = prefs.themeMode
        listOf(
            Appearance.SYSTEM to binding.tvThemeSystem,
            Appearance.LIGHT to binding.tvThemeLight,
            Appearance.DARK to binding.tvThemeDark,
        ).forEach { (mode, view) ->
            val selected = mode == current
            view.setBackgroundResource(if (selected) R.drawable.bg_apple_segment_selected else 0)
            view.setTextColor(if (selected) primary else secondary)
        }
    }

    override fun onResume() {
        super.onResume()
        renderTheme()
        binding.rowNameValue.text = prefs.displayName(PodMonitorService.state.value?.modelName)
        binding.rowModelValue.text = PodModels.nameOf(prefs.modelId)
        binding.rowStemGestureValue.text = stemGestureLabel(prefs.stemTriggerType)
        binding.rowOverlayValue.setText(
            if (Settings.canDrawOverlays(this)) R.string.overlay_granted else R.string.overlay_needed,
        )
        refreshThresholdSummary()
    }

    private fun refreshThresholdSummary() {
        val pct = prefs.lowBatteryThreshold
        binding.tvLowBatteryDesc.text = "Warn at $pct% or below"
        binding.tvLowBatteryThreshold.text = "$pct%"
    }

    private fun stemGestureLabel(type: Int): String = when (type) {
        AapClient.STEM_LONG -> "Long Press"
        else -> "Triple Press"
    }

    private fun pickStemGesture() {
        val options = arrayOf("Triple Press", "Long Press")
        val values = intArrayOf(AapClient.STEM_TRIPLE, AapClient.STEM_LONG)
        val current = values.indexOf(prefs.stemTriggerType).coerceAtLeast(0)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.stem_gesture_title)
            .setSingleChoiceItems(options, current) { dialog, which ->
                prefs.stemTriggerType = values[which]
                binding.rowStemGestureValue.text = options[which]
                PodMonitorService.syncStemConfig()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun editName() {
        val current = prefs.displayName(PodMonitorService.state.value?.modelName)
        RenameSheet.show(
            activity = this,
            current = current,
            onSave = { text ->
                prefs.customName = text
                binding.rowNameValue.text = prefs.displayName(PodMonitorService.state.value?.modelName)
                PodWidgetProvider.refreshAll(this)
            },
            onReset = {
                prefs.customName = null
                binding.rowNameValue.text = prefs.displayName(PodMonitorService.state.value?.modelName)
                PodWidgetProvider.refreshAll(this)
            },
        )
    }

    private fun pickModel() {
        val models = PodModels.all
        var selectedId = prefs.modelId
        val sheet = com.google.android.material.bottomsheet.BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.dialog_model_sheet, null)
        sheet.setContentView(view)

        val stage = view.findViewById<ProductStage>(R.id.modelStage)
        val container = view.findViewById<android.widget.LinearLayout>(R.id.modelListContainer)
        val btnDone = view.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnModelDone)

        stage.configure(PodModels.byId(selectedId) ?: models.firstOrNull())
        stage.present()

        val density = resources.displayMetrics.density
        val padH = (14 * density).toInt()
        val padV = (11 * density).toInt()
        val marginB = (8 * density).toInt()
        val iconSize = (30 * density).toInt()
        val rowViews = mutableListOf<Triple<Int, android.widget.LinearLayout, android.widget.TextView>>()

        fun refreshRows() {
            for ((id, row, badge) in rowViews) {
                val active = id == selectedId
                row.setBackgroundResource(if (active) R.drawable.bg_apple_pill else R.drawable.bg_card)
                badge.text = if (active) "Selected" else ""
                badge.visibility = if (active) android.view.View.VISIBLE else android.view.View.GONE
            }
        }

        for (model in models) {
            val row = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(padH, padV, padH, padV)
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = marginB }
                isClickable = true
                isFocusable = true
            }
            val icon = android.widget.ImageView(this).apply {
                setImageResource(if (model.isSingleHeadset) model.singleIcon else model.caseIcon)
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                layoutParams = android.widget.LinearLayout.LayoutParams(iconSize, iconSize).apply {
                    marginEnd = (12 * density).toInt()
                }
            }
            val title = android.widget.TextView(this).apply {
                text = model.name
                setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text_primary))
                textSize = 14.5f
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val badge = android.widget.TextView(this).apply {
                setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.apple_blue))
                textSize = 12f
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            }
            row.setOnClickListener {
                Haptics.tick(it)
                selectedId = model.id
                stage.configure(model)
                stage.present()
                refreshRows()
            }
            row.addView(icon)
            row.addView(title)
            row.addView(badge)
            container.addView(row)
            rowViews += Triple(model.id, row, badge)
        }
        refreshRows()

        btnDone.setOnClickListener {
            Haptics.tap(it)
            prefs.modelId = selectedId
            binding.rowModelValue.text = PodModels.nameOf(selectedId)
            sheet.dismiss()
        }
        sheet.show()
    }

    private fun confirmClearLocations() {
        ConfirmSheet.show(
            activity = this,
            title = "Clear saved locations?",
            message = "This deletes the last seen place and location history for every pair.",
            confirmText = "Clear",
            onConfirm = {
                prefs.clearAllLocations()
                android.widget.Toast.makeText(this, "Saved locations cleared", android.widget.Toast.LENGTH_SHORT).show()
            },
        )
    }

    private fun openOverlaySettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        try {
            startActivity(intent)
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
        }
    }

    private fun openBatterySettings() {
        try {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
}
