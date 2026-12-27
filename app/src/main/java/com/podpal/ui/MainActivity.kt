package com.podpal.ui

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.podpal.R
import com.podpal.core.AncMode
import com.podpal.core.Placement
import com.podpal.core.readableName
import com.podpal.core.PodLink
import com.podpal.core.PodModels
import com.podpal.core.PodState
import com.podpal.core.ScanStats
import com.podpal.core.SmartBatteryEstimator
import com.podpal.data.BatteryHistory
import com.podpal.data.Prefs
import com.podpal.data.UsageTracker
import com.podpal.databinding.ActivityMainBinding
import com.podpal.service.LocationSaver
import com.podpal.service.PodMonitorService
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: Prefs
    private lateinit var history: BatteryHistory
    private lateinit var usage: UsageTracker
    private var currentAncMode: AncMode = AncMode.OFF
    private var connected = false
    private var presented = false
    private var lastLeftInEar: Boolean? = null
    private var lastRightInEar: Boolean? = null
    private val menuBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = closeFloatingMenu()
    }
    private var menuOpen = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (missingPermissions().isEmpty()) {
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

        onBackPressedDispatcher.addCallback(this, menuBack)
        setupActions()
        binding.title.reveal()
        binding.product.root.reveal(45)
        binding.ancContainer.reveal(115)
        binding.cardTimeline.reveal(180)
        binding.dualPodLayout.reveal(130)
        binding.singleHeadsetLayout.reveal(130)
        binding.floatingDock.reveal(190, 36f)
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
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                PodMonitorService.sleepRemainingMs.collect { updateSleepBadge(it) }
            }
        }
    }

    // ─── APPLE iOS PRESS & SPRING ANIMATIONS ──────────────────────────────────

    private val iosSpring = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    private fun View.springClick(onClick: () -> Unit) {
        setOnClickListener {
            Haptics.tap(it)
            onClick()
        }
        // Let the framework handle click cancellation, keyboard and TalkBack.
        setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val down = event.actionMasked == MotionEvent.ACTION_DOWN
                    val size = if (down && motionLevel() != 0) .945f else 1f
                    view.animate().scaleX(size).scaleY(size).setStartDelay(0)
                        .setDuration(if (down) 85 else 260).setInterpolator(iosSpring).start()
                }
            }
            false
        }
    }

    private fun setupActions() {
        binding.btnQuickSettings.springClick {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.title.setOnClickListener { showRenameDialog() }
        binding.cardTimeline.springClick {
            startActivity(Intent(this, InsightsActivity::class.java))
        }
        binding.btnInsights.springClick {
            closeFloatingMenu()
            startActivity(Intent(this, InsightsActivity::class.java))
        }
        binding.btnQuickSwitch.springClick {
            closeFloatingMenu()
            Toast.makeText(this, "Switching AirPods audio to this phone…", Toast.LENGTH_SHORT).show()
            PodMonitorService.quickSwitchToPhone(this) { ok ->
                if (ok) Haptics.confirm(this)
                val msg = if (ok) "Audio switch requested" else "Pair AirPods first to switch"
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnMenuToggle.springClick {
            if (menuOpen) closeFloatingMenu() else openFloatingMenu()
        }
        binding.menuScrim.setOnClickListener { closeFloatingMenu() }

        binding.btnSettings.springClick {
            closeFloatingMenu()
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.btnRing.springClick {
            closeFloatingMenu()
            startActivity(Intent(this, FindActivity::class.java))
        }
        binding.btnSoundTest.springClick {
            closeFloatingMenu()
            startActivity(Intent(this, SoundTestActivity::class.java))
        }
        binding.btnSleepTimer.springClick {
            closeFloatingMenu()
            SleepSheet.show(this)
        }
        binding.sleepChip.springClick {
            SleepSheet.show(this)
        }
        binding.btnDevices.springClick {
            closeFloatingMenu()
            showDeviceProfileDialog()
        }
        binding.btnAssistant.springClick {
            closeFloatingMenu()
            launchAssistant()
        }
        binding.btnToggleRow.springClick {
            closeFloatingMenu()
            toggleMonitoring()
        }
    }

    private fun openFloatingMenu() {
        if (menuOpen) return
        menuOpen = true
        menuBack.isEnabled = true
        binding.menuScrim.animate().cancel()
        binding.floatingMenuStack.apply {
            animate().cancel()
            alpha = 1f
            translationY = 0f
        }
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
        menuBack.isEnabled = false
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
                ?: PodLink(this).allBondedPods().firstOrNull { it.address == activeAddr }?.readableName()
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
            onForget: (() -> Unit)? = null,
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

            val trailing = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL
            }
            trailing.addView(badge)
            if (onForget != null) {
                val forget = TextView(this).apply {
                    text = "Forget"
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.apple_red))
                    textSize = 11.5f
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                    setPadding((8 * density).toInt(), (6 * density).toInt(), (4 * density).toInt(), (6 * density).toInt())
                    setOnClickListener {
                        Haptics.tick(it)
                        onForget()
                    }
                }
                trailing.addView(forget)
            }

            row.addView(icon)
            row.addView(col)
            row.addView(trailing)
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
            val baseName = dev.readableName() ?: dev.address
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
                onForget = { confirmForgetDevice(dev.address, title, sheet) },
            )
        }

        sheet.show()
    }

    private fun confirmForgetDevice(
        address: String,
        title: String,
        sheet: com.google.android.material.bottomsheet.BottomSheetDialog,
    ) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Forget \"$title\"?")
            .setMessage("This removes its battery graph, insights and saved name from PodPal, and unpairs it from Bluetooth.")
            .setPositiveButton("Forget") { _, _ -> forgetDevice(address, sheet) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun forgetDevice(
        address: String,
        sheet: com.google.android.material.bottomsheet.BottomSheetDialog,
    ) {
        val link = PodLink(this)
        val device = link.allBondedPods().firstOrNull { it.address.equals(address, ignoreCase = true) }
        val unpaired = device != null && link.forget(device)
        prefs.forgetDevice(address)
        updateDeviceProfileBadge()
        PodMonitorService.switchDeviceProfile()
        render(PodMonitorService.state.value)
        com.podpal.ui.widget.PodWidgetProvider.refreshAll(this)
        sheet.dismiss()
        showDeviceProfileDialog()
        if (!unpaired) {
            Toast.makeText(
                this,
                "Saved data removed. Unpair it from Bluetooth settings if it stays.",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    // ─── NOISE CONTROL ────────────────────────────────────────────────────────

    private var adaptiveVisible = false

    private fun setupNoiseControls() {
        binding.btnAncNoiseCancellation.springClick {
            selectAncMode(AncMode.NOISE_CANCELLATION, sendToAap = true)
        }
        binding.btnAncOff.springClick {
            selectAncMode(AncMode.OFF, sendToAap = true)
        }
        binding.btnAncTransparency.springClick {
            selectAncMode(AncMode.TRANSPARENCY, sendToAap = true)
        }
        binding.btnAncAdaptive.springClick {
            selectAncMode(AncMode.ADAPTIVE, sendToAap = true)
        }
        selectAncMode(AncMode.OFF, sendToAap = false)
    }

    private fun selectAncMode(mode: AncMode, sendToAap: Boolean) {
        if (sendToAap && mode != currentAncMode) PodMonitorService.setAncMode(mode)
        currentAncMode = mode
        binding.product.root.react(mode)

        val activeColor = ContextCompat.getColor(this, R.color.text_primary)
        val dimColor = ContextCompat.getColor(this, R.color.text_secondary)

        val targetIndex = when (mode) {
            AncMode.NOISE_CANCELLATION -> 0
            AncMode.OFF -> 1
            AncMode.TRANSPARENCY -> 2
            AncMode.ADAPTIVE -> if (adaptiveVisible) 3 else 2
        }

        // Slide the iOS segmented thumb smoothly to the selected segment.
        binding.ancRow.post {
            val count = if (adaptiveVisible) 4f else 3f
            val segWidth = binding.ancRow.width / count
            if (segWidth > 0f) {
                val lp = binding.ancThumb.layoutParams
                if (lp.width != segWidth.toInt()) {
                    lp.width = segWidth.toInt()
                    binding.ancThumb.layoutParams = lp
                }
                val targetX = targetIndex * segWidth
                binding.ancThumb.animate().cancel()
                if (sendToAap && motionLevel() != 0) {
                    binding.ancThumb.scaleX = 1.10f
                    binding.ancThumb.animate()
                        .translationX(targetX).scaleX(1f)
                        .setDuration(260)
                        .setInterpolator(iosSpring)
                        .start()
                } else {
                    binding.ancThumb.scaleX = 1f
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
        if (adaptiveVisible) {
            applySegment(binding.ivAncAdaptive, binding.tvAncAdaptive, targetIndex == 3)
        }
    }

    // ─── AUTO-PAUSE SWITCH ────────────────────────────────────────────────────

    private fun setupAutoPause() {
        updateAutoPauseBadge()
        binding.btnAutoPauseCard.springClick {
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

    private fun updateSleepBadge(remainingMs: Long?) {
        if (!::binding.isInitialized) return
        if (remainingMs == null || remainingMs <= 0L) {
            binding.tvSleepBadge.text = "Off"
            binding.tvSleepBadge.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            binding.sleepChip.visibility = View.GONE
        } else {
            val mins = ((remainingMs + 59_000L) / 60_000L).coerceAtLeast(1L)
            binding.tvSleepBadge.text = "${mins}m"
            binding.tvSleepBadge.setTextColor(ContextCompat.getColor(this, R.color.apple_green))
            // Home screen chip: exact countdown, only while a timer is running.
            val totalSec = ((remainingMs + 999L) / 1000L).coerceAtLeast(1L)
            val h = totalSec / 3600L
            val m = (totalSec % 3600L) / 60L
            val s = totalSec % 60L
            val time = if (h > 0L) "${h}h ${m}m" else "${m}m ${s}s"
            binding.tvSleepChipTime.text = time
            binding.sleepChip.contentDescription = "Sleep timer, $time left. Tap to change."
            binding.sleepChip.visibility = View.VISIBLE
        }
    }

    override fun onResume() {
        super.onResume()
        updateAutoPauseBadge()
        updateSleepBadge(PodMonitorService.sleepRemainingMs.value)
        render(PodMonitorService.state.value)
        maybeShowWeeklyWrapped()
    }

    /** End-of-week popup: opens once on Sunday, then stays hidden until next Sunday. */
    private fun maybeShowWeeklyWrapped() {
        if (!WrappedSchedule.shouldShow(prefs)) return
        WrappedSchedule.markShown(prefs)
        startActivity(
            Intent(this, WrappedActivity::class.java)
                .putExtra(WrappedActivity.EXTRA_WEEKLY_POPUP, true),
        )
    }

    private fun renderDiagnostics() {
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
        // Android 12+ requires fine and coarse to be requested together, and
        // approximate location is accepted so Find still works.
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun missingPermissions(): List<String> {
        val missing = requiredPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }.toMutableList()
        if (LocationSaver.hasPermission(this)) {
            missing.remove(Manifest.permission.ACCESS_FINE_LOCATION)
            missing.remove(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        return missing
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
        RenameSheet.show(
            activity = this,
            current = current,
            onSave = { text ->
                val activeAddr = prefs.activeDeviceAddress
                if (activeAddr != null) prefs.setCustomNameFor(activeAddr, text)
                else prefs.customName = text
                render(PodMonitorService.state.value)
                com.podpal.ui.widget.PodWidgetProvider.refreshAll(this)
            },
            onReset = {
                val activeAddr = prefs.activeDeviceAddress
                if (activeAddr != null) prefs.setCustomNameFor(activeAddr, null)
                else prefs.customName = null
                render(PodMonitorService.state.value)
                com.podpal.ui.widget.PodWidgetProvider.refreshAll(this)
            },
        )
    }

    // ─── RENDER ───────────────────────────────────────────────────────────────

    private fun render(state: PodState?) {
        val modelId = state?.modelId?.takeIf { it != PodModels.ANY } ?: prefs.modelId
        val model = PodModels.byId(modelId)
            ?: PodModels.inferFromName(state?.modelName ?: prefs.lastName())
        binding.title.text = prefs.displayName(state?.modelName)
        val cached = state == null && (prefs.lastLeft() >= 0 || prefs.lastRight() >= 0 || prefs.lastCase() >= 0)
        binding.tvDeviceModel.setText(R.string.battery_last)
        binding.tvDeviceModel.visibility = if (cached) View.VISIBLE else View.GONE
        val justConnected = state != null && !connected
        connected = state != null

        val isSingle = model?.isSingleHeadset == true
        binding.product.root.configure(model, state?.colorCode?.takeIf { it >= 0 } ?: prefs.lastColor())
        val didPresent = justConnected || !presented
        if (didPresent) {
            presented = true
            binding.product.root.present {
                // After the opening animation, settle the stage to the real ear state.
                val latest = PodMonitorService.state.value ?: return@present
                binding.product.root.setInEar(latest.leftInEar, latest.rightInEar)
                lastLeftInEar = latest.leftInEar
                lastRightInEar = latest.rightInEar
            }
        }
        // Follow the ear sensors: a bud taken out goes into the case, a bud put in comes back out.
        val leftEar = state?.leftInEar
        val rightEar = state?.rightInEar
        if (leftEar != null && rightEar != null) {
            val prevLeft = lastLeftInEar
            val prevRight = lastRightInEar
            if (!didPresent && prevLeft != null && prevRight != null &&
                (prevLeft != leftEar || prevRight != rightEar)
            ) {
                binding.product.root.setInEar(leftEar, rightEar)
            }
            lastLeftInEar = leftEar
            lastRightInEar = rightEar
        } else {
            lastLeftInEar = null
            lastRightInEar = null
        }
        binding.singleHeadsetLayout.visibility = if (isSingle) View.VISIBLE else View.GONE
        binding.dualPodLayout.visibility = if (isSingle) View.GONE else View.VISIBLE

        val showAnc = model?.hasAnc ?: true
        val showAdaptive = showAnc && (model?.hasAdaptive == true)
        binding.noiseHeader.visibility = if (showAnc) View.VISIBLE else View.GONE
        binding.ancContainer.visibility = if (showAnc) View.VISIBLE else View.GONE
        if (adaptiveVisible != showAdaptive) {
            adaptiveVisible = showAdaptive
            binding.btnAncAdaptive.visibility = if (showAdaptive) View.VISIBLE else View.GONE
            binding.ancRow.weightSum = if (showAdaptive) 4f else 3f
            selectAncMode(currentAncMode, sendToAap = false)
        }

        val green = ContextCompat.getColor(this, R.color.apple_green)
        val blue = ContextCompat.getColor(this, R.color.apple_blue)
        val secondary = ContextCompat.getColor(this, R.color.text_secondary)

        // Connection status
        when {
            !prefs.monitoring -> {
                binding.ivStatusDot.imageTintList = ColorStateList.valueOf(secondary)
                binding.subtitle.text = getString(R.string.status_paused)
                binding.subtitle.setTextColor(secondary)
            }
            state == null -> {
                binding.ivStatusDot.imageTintList = ColorStateList.valueOf(secondary)
                binding.subtitle.text = getString(R.string.searching)
                binding.subtitle.setTextColor(secondary)
            }
            else -> {
                binding.ivStatusDot.imageTintList = ColorStateList.valueOf(green)
                binding.subtitle.setTextColor(secondary)
                binding.subtitle.text = when {
                    state.wearingBoth -> getString(R.string.status_in_ear_both)
                    state.wearingAny -> getString(R.string.status_in_ear)
                    state.lidOpen == true -> getString(R.string.status_case_open)
                    state.anyInCase -> getString(R.string.placement_in_case)
                    else -> getString(R.string.status_connected)
                }
            }
        }

        val samples = history.recent()
        val chartVisibility = if (samples.size >= 2) View.VISIBLE else View.GONE
        binding.batteryTimeline.visibility = chartVisibility
        binding.legend.visibility = chartVisibility
        binding.batteryTimeline.setSamples(samples)
        val play = UsageTracker.formatDuration(usage.playbackMsToday())
        val intr = usage.interruptionsToday()
        val conns = usage.connectionsToday()
        binding.tvTimelineInsight.text = if (samples.size < 2 && intr == 0 && conns == 0) {
            getString(R.string.history_wait)
        } else {
            "Today · $play playback · $intr interruptions · $conns connections"
        }

        // ── SINGLE HEADSET (AirPods Max) ──
        if (isSingle) {
            val pct = state?.left?.percent ?: state?.right?.percent ?: prefs.lastLeft().takeIf { it >= 0 }
            val chg = when {
                state?.left?.percent != null || state?.left?.charging == true -> state.left.charging
                state?.right?.percent != null || state?.right?.charging == true -> state.right.charging
                else -> prefs.lastLeftCharging()
            }
            binding.pbSingleBattery.show(pct, chg, binding.tvSinglePercent)
            binding.ivSingleBolt.visibility = if (chg && state != null) View.VISIBLE else View.GONE
            binding.tvSinglePercent.visibility = if (chg && state != null) View.INVISIBLE else View.VISIBLE
            val (singleText, singleColor) = when {
                chg -> getString(R.string.charging) to green
                state?.wearingAny == true -> "On Head" to green
                state != null -> getString(R.string.status_connected) to secondary
                else -> getString(R.string.unknown_battery) to secondary
            }
            binding.tvSinglePlacement.visibility = if (state == null) View.GONE else View.VISIBLE
            binding.tvSinglePlacement.text = if (chg && pct != null) "$pct%" else singleText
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
        binding.pbLeftBattery.show(left, leftCharging, binding.tvLeftPercent)
        binding.ivLeftBolt.visibility = if (leftCharging && state != null) View.VISIBLE else View.GONE
        binding.tvLeftPercent.visibility = if (leftCharging && state != null) View.INVISIBLE else View.VISIBLE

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
        binding.tvLeftPlacement.visibility = if (state == null) View.GONE else View.VISIBLE
        binding.tvLeftPlacement.text = if (leftCharging && left != null) "$left%" else leftText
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
        binding.pbRightBattery.show(right, rightCharging, binding.tvRightPercent)
        binding.ivRightBolt.visibility = if (rightCharging && state != null) View.VISIBLE else View.GONE
        binding.tvRightPercent.visibility = if (rightCharging && state != null) View.INVISIBLE else View.VISIBLE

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
        binding.tvRightPlacement.visibility = if (state == null) View.GONE else View.VISIBLE
        binding.tvRightPlacement.text = if (rightCharging && right != null) "$right%" else rightText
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

        binding.tvCaseLid.visibility = if (state == null) View.GONE else View.VISIBLE
        binding.pbCaseBattery.show(case, caseCharging, binding.tvCasePercent)
        binding.ivCaseBolt.visibility = if (caseCharging && state != null) View.VISIBLE else View.GONE
        binding.tvCasePercent.visibility = if (caseCharging && state != null) View.INVISIBLE else View.VISIBLE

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
        binding.tvCaseLid.text = if (caseCharging && case != null) "$case%" else lidText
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
