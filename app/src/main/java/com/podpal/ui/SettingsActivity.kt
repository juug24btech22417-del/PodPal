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
        prefs = Prefs(this)

        binding.toolbar.setNavigationOnClickListener {
            Haptics.tick(it)
            finish()
        }

        binding.switchAutoPause.isChecked = prefs.autoPause
        binding.switchSmartBattery.isChecked = prefs.smartBattery
        binding.switchStemAssistant.isChecked = prefs.stemAssistant
        binding.switchHaptics.isChecked = prefs.hapticsEnabled
        binding.switchPopup.isChecked = prefs.casePopup
        binding.switchLowBattery.isChecked = prefs.lowBatteryAlert
        binding.switchCaseFull.isChecked = prefs.caseFullAlert
        binding.switchSpeakInsert.isChecked = prefs.speakOnInsert
        binding.switchSpeakLow.isChecked = prefs.speakLowBattery

        binding.switchAutoPause.setOnCheckedChangeListener { v, checked ->
            prefs.autoPause = checked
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
        binding.switchHaptics.setOnCheckedChangeListener { v, checked ->
            prefs.hapticsEnabled = checked
            if (checked) Haptics.tap(v)
        }
        binding.rowStemGesture.setOnClickListener { pickStemGesture() }
        binding.rowStemAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        binding.switchPopup.setOnCheckedChangeListener { _, checked -> prefs.casePopup = checked }
        binding.switchLowBattery.setOnCheckedChangeListener { _, checked -> prefs.lowBatteryAlert = checked }
        binding.rowLowBatteryThreshold.setOnClickListener { Haptics.tick(it); pickLowBatteryThreshold() }
        binding.switchCaseFull.setOnCheckedChangeListener { _, checked -> prefs.caseFullAlert = checked }
        binding.switchSpeakInsert.setOnCheckedChangeListener { _, checked -> prefs.speakOnInsert = checked }
        binding.switchSpeakLow.setOnCheckedChangeListener { _, checked -> prefs.speakLowBattery = checked }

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
        binding.rowOverlay.setOnClickListener { openOverlaySettings() }
        binding.rowBattery.setOnClickListener { openBatterySettings() }
        binding.rowSound.setOnClickListener {
            startActivity(Intent(Settings.ACTION_SOUND_SETTINGS))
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
        binding.tvLowBatteryThreshold.text = "$pct% ›"
    }

    private fun pickLowBatteryThreshold() {
        val options = arrayOf(10, 15, 20, 25, 30)
        val labels = options.map { "$it%" }.toTypedArray()
        val current = options.indexOf(prefs.lowBatteryThreshold).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle("Low battery threshold")
            .setSingleChoiceItems(labels, current) { dialog, which ->
                prefs.lowBatteryThreshold = options[which]
                refreshThresholdSummary()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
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
        val labels = models.map { it.name }.toTypedArray()
        val current = models.indexOfFirst { it.id == prefs.modelId }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.model_title)
            .setSingleChoiceItems(labels, current) { dialog, which ->
                prefs.modelId = models[which].id
                binding.rowModelValue.text = models[which].name
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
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
