package com.podpal.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.podpal.R
import com.podpal.core.PodDeviceInfo
import com.podpal.core.PodModels
import com.podpal.data.Prefs
import com.podpal.databinding.ActivityAboutPodsBinding
import com.podpal.service.PodMonitorService
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AboutPodsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAboutPodsBinding
    private lateinit var prefs: Prefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAboutPodsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.sections.revealSections()
        prefs = Prefs(this)

        binding.toolbar.setNavigationOnClickListener {
            Haptics.tick(it)
            finish()
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                PodMonitorService.deviceInfo.collect { info ->
                    render(info)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        render(PodMonitorService.deviceInfo.value)
    }

    private fun render(info: PodDeviceInfo?) {
        val state = PodMonitorService.state.value
        val modelName = PodModels.nameOf(state?.modelId ?: prefs.modelId)

        binding.tvAboutStatus.text = when {
            info != null -> "Live hardware info · Tap any row to copy"
            state != null -> "Connected ($modelName) · Waiting for hardware info packet…"
            else -> "Connect your AirPods to read live hardware & serial details"
        }

        val rows = listOf(
            "Model" to (info?.modelNumber?.takeIf { it.isNotBlank() }?.let { "$modelName ($it)" } ?: modelName),
            "Manufacturer" to (info?.manufacturer?.takeIf { it.isNotBlank() } ?: "Apple Inc."),
            "Hardware" to (info?.hardwareVersion ?: "—"),
            "Serial Number" to (info?.serialNumber?.takeIf { it.isNotBlank() } ?: "—"),
            "Firmware" to (info?.marketingVersion ?: info?.firmwareVersion?.takeIf { it.isNotBlank() } ?: "—"),
            "Build" to (info?.firmwareVersion?.takeIf { it.isNotBlank() } ?: "—"),
            "Left Pod Serial" to (info?.leftSerial ?: "—"),
            "Right Pod Serial" to (info?.rightSerial ?: "—"),
            "Left Bonded" to formatBonded(info?.leftFirstPairedSec, info?.leftSerial != null),
            "Right Bonded" to formatBonded(info?.rightFirstPairedSec, info?.rightSerial != null),
        )

        binding.aboutCard.removeAllViews()
        val primary = ContextCompat.getColor(this, R.color.text_primary)
        val secondary = ContextCompat.getColor(this, R.color.text_secondary)
        val dividerColor = ContextCompat.getColor(this, R.color.divider)
        val padH = (16 * resources.displayMetrics.density).toInt()
        val padV = (14 * resources.displayMetrics.density).toInt()

        rows.forEachIndexed { index, (label, value) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(padH, padV, padH, padV)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (value == "—") return@setOnClickListener
                    Haptics.tick(it)
                    val cb = getSystemService(ClipboardManager::class.java)
                    cb?.setPrimaryClip(ClipData.newPlainText(label, value))
                    Toast.makeText(this@AboutPodsActivity, "$label copied", Toast.LENGTH_SHORT).show()
                }
            }

            val tvLabel = TextView(this).apply {
                text = label
                setTextColor(primary)
                textSize = 15f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val tvValue = TextView(this).apply {
                text = value
                setTextColor(secondary)
                textSize = 14f
                gravity = Gravity.END
            }
            row.addView(tvLabel)
            row.addView(tvValue)
            binding.aboutCard.addView(row)

            if (index < rows.lastIndex) {
                val div = View(this).apply {
                    setBackgroundColor(dividerColor)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        1,
                    ).apply {
                        marginStart = padH
                        marginEnd = padH
                    }
                }
                binding.aboutCard.addView(div)
            }
        }
    }

    private fun formatBonded(epochSec: Long?, hasSerial: Boolean): String {
        if (epochSec != null && epochSec > 1_000_000_000L) {
            val fmt = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
            return fmt.format(Date(epochSec * 1000L))
        }
        return if (hasSerial) "Bonded" else "—"
    }
}
