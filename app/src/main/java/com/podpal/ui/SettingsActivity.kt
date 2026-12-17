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
        binding.rowStemAccessibility.setOnClickListener {
            Haptics.tick(it)
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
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
        binding.tvThemeSystem.setOnClickListener { Haptics.tick(it); selectTheme(Appearance.SYSTEM) }
        binding.tvThemeLight.setOnClickListener { Haptics.tick(it); selectTheme(Appearance.LIGHT) }
        binding.tvThemeDark.setOnClickListener { Haptics.tick(it); selectTheme(Appearance.DARK) }
    }

    private fun selectTheme(mode: Int) {
        if (prefs.themeMode == mode) return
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
        val accEnabled = isStemAccessibilityEnabled()
        binding.rowStemAccessibilityValue.text = if (accEnabled) "Enabled" else "Tap to enable"
        binding.rowStemAccessibilityValue.setTextColor(
            ContextCompat.getColor(this, if (accEnabled) R.color.apple_green else R.color.apple_orange),
        )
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

    private fun isStemAccessibilityEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        return enabled.contains("$packageName/.service.StemAccessibilityService") ||
            enabled.contains("$packageName/com.podpal.service.StemAccessibilityService")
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
        val input = android.widget.EditText(this).apply {
            setText(current)
            setSelection(text.length)
            hint = "AirPods name"
            setSingleLine(true)
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("AirPods Name")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                prefs.customName = input.text?.toString()
                binding.rowNameValue.text = prefs.displayName(PodMonitorService.state.value?.modelName)
                PodWidgetProvider.refreshAll(this)
            }
            .setNeutralButton("Reset") { _, _ ->
                prefs.customName = null
                binding.rowNameValue.text = prefs.displayName(PodMonitorService.state.value?.modelName)
                PodWidgetProvider.refreshAll(this)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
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
