package com.podpal.ui

import android.Manifest
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.podpal.R
import com.podpal.core.AncMode
import com.podpal.core.NearbyLog
import com.podpal.core.Placement
import com.podpal.core.PodState
import com.podpal.core.ScanStats
import com.podpal.data.Prefs
import com.podpal.databinding.ActivityMainBinding
import com.podpal.service.PodMonitorService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: Prefs
    private var diagnosticsJob: Job? = null
    private var currentAncMode: AncMode = AncMode.OFF
    private var heroCardVisible = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result.values.all { it }) {
                startMonitoring()
            } else {
                Toast.makeText(this, R.string.permissions_needed, Toast.LENGTH_LONG).show()
                render(PodMonitorService.state.value)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = Prefs(this)

        setupAppleTouchInteractions()
        setupNoiseControls()
        setupAutoPause()

        binding.diagnostics.setOnClickListener {
            ScanStats.reset()
            renderDiagnostics()
            Toast.makeText(this, R.string.diag_reset, Toast.LENGTH_SHORT).show()
        }
        binding.diagnostics.setOnLongClickListener {
            val clipboard = getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("PodPal", binding.diagnostics.text))
            Toast.makeText(this, R.string.diag_copied, Toast.LENGTH_SHORT).show()
            true
        }

        ensurePermissions()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                PodMonitorService.state.collect { render(it) }
            }
        }
    }

    // ─── APPLE TOUCH SPRING ANIMATIONS ────────────────────────────────────────

    @SuppressLint("ClickableViewAccessibility")
    private fun View.appleSpringEffect(onClick: (() -> Unit)? = null) {
        setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate()
                        .scaleX(0.94f).scaleY(0.94f)
                        .setDuration(80)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
                MotionEvent.ACTION_UP -> {
                    v.animate()
                        .scaleX(1f).scaleY(1f)
                        .setDuration(220)
                        .setInterpolator(OvershootInterpolator(2.2f))
                        .withEndAction { onClick?.invoke() }
                        .start()
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    v.performClick()
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .scaleX(1f).scaleY(1f)
                        .setDuration(130)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
            }
            true
        }
    }

    private fun setupAppleTouchInteractions() {
        binding.btnQuickSettings.appleSpringEffect {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.btnSettings.appleSpringEffect {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.btnRing.appleSpringEffect {
            startActivity(Intent(this, FindActivity::class.java))
        }
        binding.btnAssistant.appleSpringEffect { launchAssistant() }
        binding.btnToggle.setOnClickListener { toggleMonitoring() }
        binding.cardLeftPod.appleSpringEffect()
        binding.cardCase.appleSpringEffect()
        binding.cardRightPod.appleSpringEffect()
    }

    // ─── NOISE CONTROL ────────────────────────────────────────────────────────

    private fun setupNoiseControls() {
        binding.btnAncNoiseCancellation.appleSpringEffect {
            selectAncMode(AncMode.NOISE_CANCELLATION, sendToAap = true)
        }
        binding.btnAncOff.appleSpringEffect {
            selectAncMode(AncMode.OFF, sendToAap = true)
        }
        binding.btnAncTransparency.appleSpringEffect {
            selectAncMode(AncMode.TRANSPARENCY, sendToAap = true)
        }
        selectAncMode(AncMode.OFF, sendToAap = false)
    }

    private fun selectAncMode(mode: AncMode, sendToAap: Boolean) {
        if (sendToAap && mode != currentAncMode) PodMonitorService.setAncMode(mode)
        currentAncMode = mode

        val selectedBg = ContextCompat.getDrawable(this, R.drawable.bg_apple_segment_selected)
        val green = ContextCompat.getColor(this, R.color.apple_green)
        val dim = ContextCompat.getColor(this, R.color.text_secondary)

        fun applySegment(
            container: View,
            icon: android.widget.ImageView,
            label: android.widget.TextView,
            active: Boolean,
        ) {
            container.background = if (active) selectedBg else null
            val tint = if (active) green else dim
            icon.imageTintList = ColorStateList.valueOf(tint)
            label.setTextColor(tint)
            // pop the selected segment
            if (active) {
                container.animate().scaleX(1.04f).scaleY(1.04f).setDuration(120)
                    .withEndAction {
                        container.animate().scaleX(1f).scaleY(1f)
                            .setDuration(180).setInterpolator(OvershootInterpolator(1.6f)).start()
                    }.start()
            }
        }

        applySegment(
            binding.btnAncNoiseCancellation, binding.ivAncNoiseCancellation,
            binding.tvAncNoiseCancellation, mode == AncMode.NOISE_CANCELLATION,
        )
        applySegment(
            binding.btnAncOff, binding.ivAncOff,
            binding.tvAncOff, mode == AncMode.OFF,
        )
        applySegment(
            binding.btnAncTransparency, binding.ivAncTransparency,
            binding.tvAncTransparency, mode == AncMode.TRANSPARENCY,
        )
    }

    // ─── AUTO-PAUSE SWITCH ────────────────────────────────────────────────────

    private fun setupAutoPause() {
        binding.switchAutoPause.isChecked = prefs.autoPause
        binding.switchAutoPause.setOnCheckedChangeListener { _, isChecked ->
            prefs.autoPause = isChecked
        }
        binding.btnAutoPauseCard.setOnClickListener {
            binding.switchAutoPause.toggle()
        }
    }

    // ─── PROGRESS RING ANIMATION ──────────────────────────────────────────────

    private fun animateRing(progressBar: ProgressBar, target: Int) {
        val from = progressBar.progress
        if (from == target) return
        ValueAnimator.ofInt(from, target).apply {
            duration = 600
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener { progressBar.progress = it.animatedValue as Int }
            start()
        }
    }

    private fun animateBar(progressBar: ProgressBar, target: Int) {
        val from = progressBar.progress
        if (from == target) return
        ObjectAnimator.ofInt(progressBar, "progress", from, target).apply {
            duration = 500
            interpolator = DecelerateInterpolator()
            start()
        }
    }

    // ─── CARD ENTRANCE ANIMATION ──────────────────────────────────────────────

    private fun animateCardEntrance() {
        if (heroCardVisible) return
        heroCardVisible = true
        // staggered fade+slide-up for each card
        val targets = listOf(
            binding.cardLeftPod.parent as View, // the hero card
        )
        val card = binding.root.findViewById<View>(R.id.cardLeftPod)?.parent as? View ?: return
        card.alpha = 0f
        card.translationY = 32f
        card.animate()
            .alpha(1f).translationY(0f)
            .setDuration(380).setStartDelay(60)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    // ─── LIFECYCLE ────────────────────────────────────────────────────────────

    override fun onResume() {
        super.onResume()
        binding.switchAutoPause.isChecked = prefs.autoPause
        render(PodMonitorService.state.value)
        diagnosticsJob?.cancel()
        diagnosticsJob = lifecycleScope.launch {
            while (isActive) {
                renderDiagnostics()
                delay(1000)
            }
        }
    }

    override fun onPause() {
        diagnosticsJob?.cancel()
        diagnosticsJob = null
        super.onPause()
    }

    // ─── DIAGNOSTICS ──────────────────────────────────────────────────────────

    private fun renderDiagnostics() {
        val view = binding.diagnostics
        if (PodMonitorService.state.value != null) {
            view.visibility = View.GONE; return
        }
        view.visibility = View.VISIBLE
        val total = ScanStats.total.get()
        val apple = ScanStats.apple.get()
        val proximity = ScanStats.proximity.get()
        val decoded = ScanStats.decoded.get()
        val text = buildString {
            append(
                if (ScanStats.running) getString(R.string.diag_scanning, total, apple, proximity, decoded)
                else getString(R.string.diag_stopped),
            )
            ScanStats.error?.let { append("\n").append(getString(R.string.diag_error, it)) }
            ScanStats.config?.let { append("\n").append(getString(R.string.diag_config, it)) }
            if (ScanStats.running) {
                when {
                    total == 0 -> append("\n").append(getString(R.string.diag_no_packets))
                    proximity == 0 -> {
                        append("\n").append(getString(R.string.diag_no_proximity))
                        append("\n").append(getString(R.string.diag_retry))
                        val types = ScanStats.typeSummary()
                        if (types.isNotEmpty()) append("\n").append(getString(R.string.diag_types, types))
                        append("\n").append(getString(R.string.diag_advertisers, NearbyLog.distinctCount()))
                        NearbyLog.snapshot().sortedByDescending { it.rssi }.take(5).forEach { d ->
                            append("\n").append(getString(R.string.diag_nearby, d.label(), d.typeLabel(), d.rssi))
                        }
                        pairedAirPodsHint()?.let { append("\n").append(it) }
                        val raw = ScanStats.rawSummary()
                        if (raw.isNotEmpty()) { append("\n").append(getString(R.string.diag_raw)); append("\n").append(raw) }
                        append("\n").append(getString(R.string.diag_pairing_hint))
                    }
                    decoded == 0 -> {
                        if (ScanStats.pairingMode.get() > 0 && ScanStats.linkStatus?.startsWith("paired") == true)
                            append("\n").append(getString(R.string.diag_pairing_offline))
                        if (ScanStats.pairingMode.get() > 0)
                            append("\n").append(getString(R.string.diag_pairing_short, ScanStats.lastPairingModel ?: "AirPods"))
                        else
                            append("\n").append(getString(R.string.diag_rejected, ScanStats.lastReject ?: "unknown"))
                        (ScanStats.lastProximityHex ?: ScanStats.lastAppleHex)?.let { h ->
                            append("\n").append(getString(R.string.diag_hex, h))
                        }
                    }
                }
                ScanStats.linkStatus?.let { append("\n").append(getString(R.string.diag_link, it)) }
                ScanStats.aapStatus?.let { append("\n").append(getString(R.string.diag_aap, it)) }
                val history = ScanStats.configHistorySummary()
                if (decoded == 0 && history.isNotEmpty()) {
                    append("\n").append(getString(R.string.diag_config_history))
                    append("\n").append(history)
                }
            }
        }
        view.text = text
    }

    private var pairedHint: String? = null
    private var pairedHintLoaded = false

    private fun pairedAirPodsHint(): String? {
        if (pairedHintLoaded) return pairedHint
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return null
        val bonded = try { getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices } catch (e: Exception) { null } ?: return null
        val pods = bonded.filter { it.name?.let { n -> n.contains("airpods", true) || n.contains("beats", true) } == true }
        pairedHintLoaded = true
        pairedHint = if (pods.isEmpty()) null
        else getString(R.string.diag_paired_many, pods.joinToString(", ") { it.name ?: it.address })
        return pairedHint
    }

    // ─── PERMISSIONS ──────────────────────────────────────────────────────────

    private fun requiredPermissions(): List<String> = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(Manifest.permission.BLUETOOTH_SCAN); add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun missingPermissions() = requiredPermissions().filter {
        ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
    }

    private fun ensurePermissions() {
        val missing = missingPermissions()
        if (missing.isEmpty()) startMonitoring() else permissionLauncher.launch(missing.toTypedArray())
    }

    private fun startMonitoring() {
        if (missingPermissions().isNotEmpty()) return
        PodMonitorService.start(this)
        prefs.monitoring = true
        binding.btnToggle.setText(R.string.stop_monitoring)
    }

    private fun toggleMonitoring() {
        if (prefs.monitoring) {
            PodMonitorService.stop(this)
            binding.btnToggle.setText(R.string.start_monitoring)
            binding.subtitle.setText(R.string.status_paused)
            binding.ivStatusDot.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.text_secondary))
            binding.subtitle.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        } else {
            if (missingPermissions().isNotEmpty()) permissionLauncher.launch(missingPermissions().toTypedArray())
            else startMonitoring()
        }
    }

    // ─── RENDER ───────────────────────────────────────────────────────────────

    private fun render(state: PodState?) {
        binding.title.text = state?.modelName ?: prefs.lastName()
        binding.tvDeviceModel.text = "AirPods Pro (1st generation)"

        val green = ContextCompat.getColor(this, R.color.apple_green)
        val orange = ContextCompat.getColor(this, R.color.apple_orange)
        val secondary = ContextCompat.getColor(this, R.color.text_secondary)

        // Status pill
        when {
            !prefs.monitoring -> {
                binding.ivStatusDot.imageTintList = ColorStateList.valueOf(secondary)
                binding.subtitle.text = getString(R.string.status_paused)
                binding.subtitle.setTextColor(secondary)
            }
            state == null -> {
                binding.ivStatusDot.imageTintList = ColorStateList.valueOf(orange)
                binding.subtitle.text = getString(R.string.status_waiting)
                binding.subtitle.setTextColor(orange)
            }
            else -> {
                binding.ivStatusDot.imageTintList = ColorStateList.valueOf(green)
                binding.subtitle.setTextColor(green)
                binding.subtitle.text = when {
                    state.wearingBoth -> getString(R.string.status_in_ear_both)
                    state.wearingAny -> getString(R.string.status_in_ear)
                    state.lidOpen == true -> getString(R.string.status_case_open)
                    state.anyInCase -> getString(R.string.placement_in_case)
                    else -> getString(R.string.status_connected)
                }
                animateCardEntrance()
            }
        }

        // ── LEFT POD ──
        val left = state?.left?.percent ?: prefs.lastLeft().takeIf { it >= 0 }
        val leftCharging = state?.left?.charging ?: prefs.lastLeftCharging()
        binding.tvLeftPercent.text = if (left != null) "$left%" else getString(R.string.unknown_battery)
        binding.ivLeftBolt.visibility = if (leftCharging) View.VISIBLE else View.GONE
        animateRing(binding.pbLeftBattery, left ?: 0)

        val (leftText, leftColor) = when {
            state?.leftPlacement == Placement.IN_EAR || state?.leftInEar == true ->
                getString(R.string.placement_in_ear) to green
            state?.leftPlacement == Placement.IN_CASE || state?.leftInCase == true ->
                getString(R.string.placement_in_case) to ContextCompat.getColor(this, R.color.apple_blue)
            state != null ->
                getString(R.string.placement_outside) to secondary
            else -> getString(R.string.unknown_battery) to secondary
        }
        binding.tvLeftPlacement.text = leftText
        binding.tvLeftPlacement.setTextColor(leftColor)

        val leftEst = if (prefs.smartBattery && !leftCharging) PodMonitorService.leftEstimate(left) else null
        binding.tvLeftEstimate.text = leftEst
        binding.tvLeftEstimate.visibility = if (leftEst != null) View.VISIBLE else View.GONE

        // ── RIGHT POD ──
        val right = state?.right?.percent ?: prefs.lastRight().takeIf { it >= 0 }
        val rightCharging = state?.right?.charging ?: prefs.lastRightCharging()
        binding.tvRightPercent.text = if (right != null) "$right%" else getString(R.string.unknown_battery)
        binding.ivRightBolt.visibility = if (rightCharging) View.VISIBLE else View.GONE
        animateRing(binding.pbRightBattery, right ?: 0)

        val (rightText, rightColor) = when {
            state?.rightPlacement == Placement.IN_EAR || state?.rightInEar == true ->
                getString(R.string.placement_in_ear) to green
            state?.rightPlacement == Placement.IN_CASE || state?.rightInCase == true ->
                getString(R.string.placement_in_case) to ContextCompat.getColor(this, R.color.apple_blue)
            state != null ->
                getString(R.string.placement_outside) to secondary
            else -> getString(R.string.unknown_battery) to secondary
        }
        binding.tvRightPlacement.text = rightText
        binding.tvRightPlacement.setTextColor(rightColor)

        val rightEst = if (prefs.smartBattery && !rightCharging) PodMonitorService.rightEstimate(right) else null
        binding.tvRightEstimate.text = rightEst
        binding.tvRightEstimate.visibility = if (rightEst != null) View.VISIBLE else View.GONE

        // ── CASE ──
        val case = state?.caseBattery?.percent ?: prefs.lastCase().takeIf { it >= 0 }
        val caseCharging = state?.caseBattery?.charging ?: prefs.lastCaseCharging()

        if (caseCharging) {
            // Always show charging bolt even if percent is 0 or unknown
            binding.ivCaseBolt.visibility = View.VISIBLE
            binding.tvCasePercent.text = if (case != null) "$case%" else getString(R.string.charging)
            animateBar(binding.pbCaseBattery, case ?: 0)
        } else if (case != null) {
            binding.ivCaseBolt.visibility = View.GONE
            binding.tvCasePercent.text = "$case%"
            animateBar(binding.pbCaseBattery, case)
        } else {
            binding.ivCaseBolt.visibility = View.GONE
            binding.tvCasePercent.text = getString(R.string.unknown_battery)
            animateBar(binding.pbCaseBattery, 0)
        }

        val (lidText, lidColor) = when {
            state?.lidOpen == true || state?.anyInCase == true ->
                getString(R.string.case_open) to green
            state != null -> getString(R.string.case_closed) to secondary
            else -> getString(R.string.unknown_battery) to secondary
        }
        binding.tvCaseLid.text = lidText
        binding.tvCaseLid.setTextColor(lidColor)

        val caseEst = if (prefs.smartBattery && !caseCharging) PodMonitorService.caseEstimate(case) else null
        binding.tvCaseEstimate.text = caseEst
        binding.tvCaseEstimate.visibility = if (caseEst != null) View.VISIBLE else View.GONE

        // ── ANC sync from device ──
        state?.ancMode?.let { if (it != currentAncMode) selectAncMode(it, sendToAap = false) }

        binding.btnToggle.setText(if (prefs.monitoring) R.string.stop_monitoring else R.string.start_monitoring)
        if (state != null) binding.diagnostics.visibility = View.GONE
    }

    private fun launchAssistant() {
        listOf(Intent(Intent.ACTION_VOICE_COMMAND), Intent(Intent.ACTION_ASSIST)).forEach { intent ->
            try { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: Exception) {}
        }
        Toast.makeText(this, R.string.no_assistant, Toast.LENGTH_SHORT).show()
    }
}
