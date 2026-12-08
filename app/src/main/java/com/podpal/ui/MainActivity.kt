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
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.progressindicator.BaseProgressIndicator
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
import com.podpal.core.PodColors
import com.podpal.core.PodLink
import com.podpal.core.PodModels
import com.podpal.core.PodState
import com.podpal.core.ScanStats
import com.podpal.core.SmartBatteryEstimator
import com.podpal.data.BatteryHistory
import com.podpal.data.Prefs
import com.podpal.data.UsageTracker
import com.podpal.databinding.ActivityMainBinding
import com.podpal.service.PodMonitorService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: Prefs
    private lateinit var history: BatteryHistory
    private lateinit var usage: UsageTracker
    private var diagnosticsJob: Job? = null
    private var currentAncMode: AncMode = AncMode.OFF
    private var heroCardVisible = false
    private var menuOpen = false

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
        history = BatteryHistory(this)
        usage = UsageTracker(this)
        history.seedLastKnown(prefs)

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

    // ─── APPLE iOS PRESS & SPRING ANIMATIONS ──────────────────────────────────

    private val iosSpring = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    @SuppressLint("ClickableViewAccessibility")
    private fun View.appleSpringEffect(onClick: (() -> Unit)? = null) {
        setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    Haptics.tick(v)
                    v.animate()
                        .scaleX(0.97f).scaleY(0.97f).alpha(0.8f)
                        .setDuration(90)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
                MotionEvent.ACTION_UP -> {
                    Haptics.tap(v)
                    v.animate()
                        .scaleX(1f).scaleY(1f).alpha(1f)
                        .setDuration(240)
                        .setInterpolator(iosSpring)
                        .withEndAction { onClick?.invoke() }
                        .start()
                    v.performClick()
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .scaleX(1f).scaleY(1f).alpha(1f)
                        .setDuration(150)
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
        binding.title.setOnClickListener { showRenameDialog() }
        binding.cardTimeline.appleSpringEffect {
            startActivity(Intent(this, InsightsActivity::class.java))
        }
        binding.btnInsights.appleSpringEffect {
            closeFloatingMenu()
            startActivity(Intent(this, InsightsActivity::class.java))
        }
        binding.btnQuickSwitch.appleSpringEffect {
            closeFloatingMenu()
            Toast.makeText(this, "Switching AirPods audio to this phone…", Toast.LENGTH_SHORT).show()
            PodMonitorService.quickSwitchToPhone(this) { ok ->
                if (ok) Haptics.confirm(this)
                val msg = if (ok) "Audio switch requested" else "Pair AirPods first to switch"
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnMenuToggle.appleSpringEffect {
            if (menuOpen) closeFloatingMenu() else openFloatingMenu()
        }
        binding.menuScrim.setOnClickListener { closeFloatingMenu() }

        binding.btnSettings.appleSpringEffect {
            closeFloatingMenu()
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.btnRing.appleSpringEffect {
            closeFloatingMenu()
            startActivity(Intent(this, FindActivity::class.java))
        }
        binding.btnDevices.appleSpringEffect {
            closeFloatingMenu()
            showDeviceProfileDialog()
        }
        binding.btnAssistant.appleSpringEffect {
            closeFloatingMenu()
            launchAssistant()
        }
        binding.btnToggleRow.appleSpringEffect {
            closeFloatingMenu()
            toggleMonitoring()
        }
        binding.cardLeftPod.appleSpringEffect()
        binding.cardCase.appleSpringEffect()
        binding.cardRightPod.appleSpringEffect()
    }

    private fun openFloatingMenu() {
        if (menuOpen) return
        menuOpen = true
        updateDeviceProfileBadge()
        binding.menuScrim.visibility = View.VISIBLE
        binding.menuScrim.animate().alpha(1f).setDuration(200).start()
        binding.btnMenuToggle.animate().rotation(45f).setDuration(240).setInterpolator(iosSpring).start()

        binding.floatingMenuStack.visibility = View.VISIBLE
        val count = binding.floatingMenuStack.childCount
        for (i in 0 until count) {
            val child = binding.floatingMenuStack.getChildAt(i)
            child.alpha = 0f
            child.translationY = 28f
            child.scaleX = 0.92f
            child.scaleY = 0.92f
            val reverseDelay = (count - 1 - i) * 32L
            child.animate()
                .alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setStartDelay(reverseDelay)
                .setDuration(260)
                .setInterpolator(iosSpring)
                .start()
        }
    }

    private fun closeFloatingMenu() {
        if (!menuOpen) return
        menuOpen = false
        binding.btnMenuToggle.animate().rotation(0f).setDuration(220).setInterpolator(iosSpring).start()
        binding.menuScrim.animate().alpha(0f).setDuration(180).withEndAction {
            binding.menuScrim.visibility = View.GONE
        }.start()
        binding.floatingMenuStack.animate().alpha(0f).translationY(16f).setDuration(180).withEndAction {
            binding.floatingMenuStack.visibility = View.GONE
            binding.floatingMenuStack.alpha = 1f
            binding.floatingMenuStack.translationY = 0f
        }.start()
    }

    private fun updateDeviceProfileBadge() {
        val activeAddr = prefs.activeDeviceAddress
        val label = if (activeAddr == null) {
            "Auto"
        } else {
            prefs.customNameFor(activeAddr)
                ?: PodLink(this).allBondedPods().firstOrNull { it.address == activeAddr }?.name
                ?: "Selected"
        }
        binding.tvDeviceProfileBadge.text = label
    }

    private fun showDeviceProfileDialog() {
        val link = PodLink(this)
        val bonded = link.allBondedPods()
        val sheet = com.google.android.material.bottomsheet.BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.dialog_devices_sheet, null)
        sheet.setContentView(view)

        val container = view.findViewById<LinearLayout>(R.id.devicesListContainer)
        val btnRename = view.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnSheetRename)
        btnRename.setOnClickListener {
            Haptics.tick(it)
            sheet.dismiss()
            showRenameDialog()
        }

        val currentAddr = prefs.activeDeviceAddress
        val density = resources.displayMetrics.density
        val padH = (14 * density).toInt()
        val padV = (12 * density).toInt()
        val marginB = (10 * density).toInt()
        val iconSize = (34 * density).toInt()

        fun addProfileRow(
            address: String?,
            titleText: String,
            subtitleText: String,
            iconRes: Int,
            isSelected: Boolean,
        ) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setBackgroundResource(if (isSelected) R.drawable.bg_apple_pill else R.drawable.bg_card)
                setPadding(padH, padV, padH, padV)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = marginB }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    Haptics.tap(it)
                    prefs.activeDeviceAddress = address
                    updateDeviceProfileBadge()
                    PodMonitorService.switchDeviceProfile()
                    render(PodMonitorService.state.value)
                    sheet.dismiss()
                }
            }

            val icon = android.widget.ImageView(this).apply {
                setImageResource(iconRes)
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(iconSize, iconSize).apply {
                    marginEnd = (12 * density).toInt()
                }
            }

            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val title = TextView(this).apply {
                text = titleText
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                textSize = 15f
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            }
            val sub = TextView(this).apply {
                text = subtitleText
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
                textSize = 12f
            }
            col.addView(title)
            col.addView(sub)

            val badge = TextView(this).apply {
                text = if (isSelected) "Active" else "Switch"
                setTextColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        if (isSelected) R.color.apple_blue else R.color.text_secondary,
                    ),
                )
                textSize = 12f
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            }

            row.addView(icon)
            row.addView(col)
            row.addView(badge)
            container.addView(row)
        }

        addProfileRow(
            address = null,
            titleText = "Auto",
            subtitleText = "Use whichever AirPods or Beats are connected",
            iconRes = R.drawable.pod_pro_case,
            isSelected = currentAddr == null,
        )

        for (dev in bonded) {
            val baseName = dev.name ?: dev.address
            val custom = prefs.customNameFor(dev.address)
            val title = custom ?: baseName
            val model = PodModels.inferFromName(baseName)
            val iconRes = if (model?.isSingleHeadset == true) model.singleIcon else (model?.caseIcon ?: R.drawable.pod_pro_case)
            val sub = buildString {
                if (custom != null && custom != baseName) append("$baseName · ")
                append(model?.name ?: "AirPods")
            }
            addProfileRow(
                address = dev.address,
                titleText = title,
                subtitleText = sub,
                iconRes = iconRes,
                isSelected = currentAddr == dev.address,
            )
        }

        sheet.show()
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

        val activeColor = ContextCompat.getColor(this, R.color.text_primary)
        val dimColor = ContextCompat.getColor(this, R.color.text_secondary)

        val targetIndex = when (mode) {
            AncMode.NOISE_CANCELLATION -> 0
            AncMode.OFF -> 1
            AncMode.TRANSPARENCY, AncMode.ADAPTIVE -> 2
        }

        // Slide the iOS segmented thumb smoothly to the selected segment.
        binding.ancRow.post {
            val segWidth = binding.ancRow.width / 3f
            if (segWidth > 0f) {
                val lp = binding.ancThumb.layoutParams
                if (lp.width != segWidth.toInt()) {
                    lp.width = segWidth.toInt()
                    binding.ancThumb.layoutParams = lp
                }
                val targetX = targetIndex * segWidth
                if (sendToAap) {
                    binding.ancThumb.animate()
                        .translationX(targetX)
                        .setDuration(260)
                        .setInterpolator(iosSpring)
                        .start()
                } else {
                    binding.ancThumb.translationX = targetX
                }
            }
        }

        fun applySegment(
            icon: android.widget.ImageView,
            label: android.widget.TextView,
            active: Boolean,
        ) {
            val tint = if (active) activeColor else dimColor
            icon.imageTintList = ColorStateList.valueOf(tint)
            label.setTextColor(tint)
        }

        applySegment(binding.ivAncNoiseCancellation, binding.tvAncNoiseCancellation, targetIndex == 0)
        applySegment(binding.ivAncOff, binding.tvAncOff, targetIndex == 1)
        applySegment(binding.ivAncTransparency, binding.tvAncTransparency, targetIndex == 2)
    }

    // ─── AUTO-PAUSE SWITCH ────────────────────────────────────────────────────

    private fun setupAutoPause() {
        updateAutoPauseBadge()
        binding.btnAutoPauseCard.appleSpringEffect {
            prefs.autoPause = !prefs.autoPause
            updateAutoPauseBadge()
        }
    }

    private fun updateAutoPauseBadge() {
        val on = prefs.autoPause
        binding.tvAutoPauseBadge.text = if (on) "On" else "Off"
        binding.tvAutoPauseBadge.setTextColor(
            ContextCompat.getColor(this, if (on) R.color.apple_green else R.color.text_secondary),
        )
    }

    // ─── PROGRESS RING ANIMATION ──────────────────────────────────────────────

    private fun animateRing(indicator: BaseProgressIndicator<*>, target: Int) {
        if (indicator.progress == target) return
        indicator.setProgressCompat(target, true)
    }

    private fun animateBar(indicator: BaseProgressIndicator<*>, target: Int) {
        if (indicator.progress == target) return
        indicator.setProgressCompat(target, true)
    }

    // ─── CARD ENTRANCE ANIMATION ──────────────────────────────────────────────

    private fun animateCardEntrance() {
        if (heroCardVisible) return
        heroCardVisible = true
        val cards = listOf(binding.heroCard, binding.cardTimeline, binding.ancContainer)
        cards.forEachIndexed { index, view ->
            view.alpha = 0f
            view.translationY = 18f
            view.animate()
                .alpha(1f).translationY(0f)
                .setDuration(320)
                .setStartDelay(index * 45L)
                .setInterpolator(iosSpring)
                .start()
        }
    }

    // ─── LIFECYCLE ────────────────────────────────────────────────────────────

    override fun onResume() {
        super.onResume()
        updateAutoPauseBadge()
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
        // Keep the Apple-style dashboard clean; do not dump raw debug logs above the hero card.
        binding.diagnostics.visibility = View.GONE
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

    private fun showRenameDialog() {
        val current = prefs.displayName(PodMonitorService.state.value?.modelName)
        val input = android.widget.EditText(this).apply {
            setText(current)
            setSelection(text.length)
            hint = "AirPods name"
            setSingleLine(true)
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("AirPods Name")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val text = input.text?.toString()
                val activeAddr = prefs.activeDeviceAddress
                if (activeAddr != null) prefs.setCustomNameFor(activeAddr, text)
                else prefs.customName = text
                render(PodMonitorService.state.value)
                com.podpal.ui.widget.PodWidgetProvider.refreshAll(this)
            }
            .setNeutralButton("Reset") { _, _ ->
                val activeAddr = prefs.activeDeviceAddress
                if (activeAddr != null) prefs.setCustomNameFor(activeAddr, null)
                else prefs.customName = null
                render(PodMonitorService.state.value)
                com.podpal.ui.widget.PodWidgetProvider.refreshAll(this)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ─── RENDER ───────────────────────────────────────────────────────────────

    private fun render(state: PodState?) {
        val modelId = state?.modelId?.takeIf { it != PodModels.ANY } ?: prefs.modelId
        val model = PodModels.byId(modelId)
            ?: PodModels.inferFromName(state?.modelName ?: prefs.lastName())
        binding.title.text = prefs.displayName(state?.modelName)
        binding.tvDeviceModel.text = model?.name ?: PodModels.nameOf(modelId)

        val isSingle = model?.isSingleHeadset == true
        binding.singleHeadsetLayout.visibility = if (isSingle) View.VISIBLE else View.GONE
        binding.dualPodLayout.visibility = if (isSingle) View.GONE else View.VISIBLE

        val showAnc = model?.hasAnc ?: true
        binding.tvNoiseControlHeader.visibility = if (showAnc) View.VISIBLE else View.GONE
        binding.ancContainer.visibility = if (showAnc) View.VISIBLE else View.GONE

        if (!isSingle) {
            binding.ivLeftPod.setImageResource(model?.leftIcon ?: R.drawable.pod_pro_left)
            binding.ivRightPod.setImageResource(model?.rightIcon ?: R.drawable.pod_pro_right)
            binding.ivCase.setImageResource(model?.caseIcon ?: R.drawable.pod_pro_case)
        } else {
            binding.ivSinglePod.setImageResource(model?.singleIcon ?: R.drawable.pod_max)
            val colorCode = state?.colorCode?.takeIf { it >= 0 } ?: prefs.lastColor()
            PodColors.applyHeadsetTint(binding.ivSinglePod, model, colorCode)
        }

        val green = ContextCompat.getColor(this, R.color.apple_green)
        val blue = ContextCompat.getColor(this, R.color.apple_blue)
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

        binding.batteryTimeline.setSamples(history.recent())
        val play = UsageTracker.formatDuration(usage.playbackMsToday())
        val intr = usage.interruptionsToday()
        val conns = usage.connectionsToday()
        binding.tvTimelineInsight.text = "Today: $play playback · $intr interruptions · $conns connections"

        // ── SINGLE HEADSET (AirPods Max) ──
        if (isSingle) {
            val pct = state?.left?.percent ?: state?.right?.percent ?: prefs.lastLeft().takeIf { it >= 0 }
            val chg = state?.left?.charging ?: state?.right?.charging ?: prefs.lastLeftCharging()
            binding.tvSinglePercent.text = if (pct != null) "$pct%" else getString(R.string.unknown_battery)
            binding.ivSingleBolt.visibility = if (chg) View.VISIBLE else View.GONE
            binding.pbSingleBattery.setIndicatorColor(if (chg) green else blue)
            animateRing(binding.pbSingleBattery, pct ?: 0)
            val (singleText, singleColor) = when {
                chg -> getString(R.string.charging) to green
                state?.wearingAny == true -> "On Head" to green
                state != null -> getString(R.string.status_connected) to secondary
                else -> getString(R.string.unknown_battery) to secondary
            }
            binding.tvSinglePlacement.text = singleText
            binding.tvSinglePlacement.setTextColor(singleColor)
            val singleEst = if (prefs.smartBattery && !chg && pct != null) {
                PodMonitorService.caseEstimate(pct) ?: SmartBatteryEstimator.baselineEstimate(pct, true)
            } else null
            binding.tvSingleEstimate.text = singleEst
            binding.tvSingleEstimate.visibility = if (singleEst != null) View.VISIBLE else View.GONE
        }

        // ── LEFT POD ──
        val left = state?.left?.percent ?: prefs.lastLeft().takeIf { it >= 0 }
        val leftCharging = if (state?.left?.percent != null || state?.left?.charging == true) {
            state.left.charging
        } else {
            prefs.lastLeftCharging()
        }
        binding.tvLeftPercent.text = if (left != null) "$left%" else getString(R.string.unknown_battery)
        binding.ivLeftBolt.visibility = if (leftCharging) View.VISIBLE else View.GONE
        binding.pbLeftBattery.setIndicatorColor(if (leftCharging) green else blue)
        animateRing(binding.pbLeftBattery, left ?: 0)

        val (leftText, leftColor) = when {
            leftCharging && state?.leftInEar != true ->
                getString(R.string.charging) to green
            state?.leftPlacement == Placement.IN_EAR || state?.leftInEar == true ->
                getString(R.string.placement_in_ear) to green
            state?.leftPlacement == Placement.IN_CASE || state?.leftInCase == true ->
                getString(R.string.placement_in_case) to blue
            state != null ->
                getString(R.string.placement_outside) to secondary
            else -> getString(R.string.unknown_battery) to secondary
        }
        binding.tvLeftPlacement.text = leftText
        binding.tvLeftPlacement.setTextColor(leftColor)
        binding.cardLeftPod.contentDescription =
            "Left AirPod ${if (left != null) "$left percent" else "unknown"}, $leftText"

        val leftEst = if (prefs.smartBattery && !leftCharging && left != null) {
            PodMonitorService.leftEstimate(left) ?: SmartBatteryEstimator.baselineEstimate(left, false)
        } else null
        binding.tvLeftEstimate.text = leftEst
        binding.tvLeftEstimate.visibility = if (leftEst != null) View.VISIBLE else View.GONE

        // ── RIGHT POD ──
        val right = state?.right?.percent ?: prefs.lastRight().takeIf { it >= 0 }
        val rightCharging = if (state?.right?.percent != null || state?.right?.charging == true) {
            state.right.charging
        } else {
            prefs.lastRightCharging()
        }
        binding.tvRightPercent.text = if (right != null) "$right%" else getString(R.string.unknown_battery)
        binding.ivRightBolt.visibility = if (rightCharging) View.VISIBLE else View.GONE
        binding.pbRightBattery.setIndicatorColor(if (rightCharging) green else blue)
        animateRing(binding.pbRightBattery, right ?: 0)

        val (rightText, rightColor) = when {
            rightCharging && state?.rightInEar != true ->
                getString(R.string.charging) to green
            state?.rightPlacement == Placement.IN_EAR || state?.rightInEar == true ->
                getString(R.string.placement_in_ear) to green
            state?.rightPlacement == Placement.IN_CASE || state?.rightInCase == true ->
                getString(R.string.placement_in_case) to blue
            state != null ->
                getString(R.string.placement_outside) to secondary
            else -> getString(R.string.unknown_battery) to secondary
        }
        binding.tvRightPlacement.text = rightText
        binding.tvRightPlacement.setTextColor(rightColor)
        binding.cardRightPod.contentDescription =
            "Right AirPod ${if (right != null) "$right percent" else "unknown"}, $rightText"

        val rightEst = if (prefs.smartBattery && !rightCharging && right != null) {
            PodMonitorService.rightEstimate(right) ?: SmartBatteryEstimator.baselineEstimate(right, false)
        } else null
        binding.tvRightEstimate.text = rightEst
        binding.tvRightEstimate.visibility = if (rightEst != null) View.VISIBLE else View.GONE

        // ── CASE ──
        val case = state?.caseBattery?.percent ?: prefs.lastCase().takeIf { it >= 0 }
        val caseCharging = if (state?.caseBattery?.percent != null || state?.caseBattery?.charging == true) {
            state.caseBattery.charging
        } else {
            prefs.lastCaseCharging()
        }

        binding.pbCaseBattery.setIndicatorColor(if (caseCharging) green else blue)
        if (caseCharging) {
            binding.ivCaseBolt.visibility = View.VISIBLE
            binding.tvCasePercent.text = if (case != null) "$case%" else getString(R.string.charging)
            animateBar(binding.pbCaseBattery, case ?: 100)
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
            caseCharging && (state?.lidOpen == true || state?.anyInCase == true) ->
                "${getString(R.string.case_open)} · ${getString(R.string.charging)}" to green
            caseCharging ->
                getString(R.string.charging) to green
            state?.lidOpen == true || state?.anyInCase == true ->
                getString(R.string.case_open) to green
            state != null -> getString(R.string.case_closed) to secondary
            else -> getString(R.string.unknown_battery) to secondary
        }
        binding.tvCaseLid.text = lidText
        binding.tvCaseLid.setTextColor(lidColor)

        val caseEst = if (prefs.smartBattery && !caseCharging && case != null) {
            PodMonitorService.caseEstimate(case) ?: SmartBatteryEstimator.baselineEstimate(case, true)
        } else null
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
