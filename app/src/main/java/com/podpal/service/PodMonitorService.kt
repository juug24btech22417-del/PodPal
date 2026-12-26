package com.podpal.service

import com.podpal.core.readableName

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import com.podpal.core.AapClient
import com.podpal.core.PodDeviceInfo
import com.podpal.core.PodLink
import com.podpal.core.PodScanner
import com.podpal.core.PodState
import com.podpal.core.SmartBatteryEstimator
import com.podpal.data.BatteryHistory
import com.podpal.data.Prefs
import com.podpal.data.SavedLocation
import com.podpal.data.UsageTracker
import com.podpal.ui.PopupActivity
import com.podpal.ui.widget.PodWidgetProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Long running scanner. It runs as a foreground service, which is the only way
 * Android lets an app react to Bluetooth while it is closed. That is what makes
 * the case-open popup work with the app swiped away.
 */
class PodMonitorService : Service() {

    private lateinit var prefs: Prefs
    private lateinit var history: BatteryHistory
    private lateinit var usage: UsageTracker
    private lateinit var notifier: Notifier
    private var scanner: PodScanner? = null
    private var aap: AapClient? = null
    private var link: PodLink? = null
    private var connectReceiver: BluetoothConnectReceiver? = null
    private var speaker: Speaker? = null
    private var lastPlaybackTickAt = 0L
    private var wasConnected = false
    private var wasAnyCharging = false
    private var preferredAncBeforeAuto: com.podpal.core.AncMode? = null
    private var autoAncReason: String? = null
    private var audioModeListener: Any? = null

    private val handler = Handler(Looper.getMainLooper())

    private var lastState: PodState? = null
    private var previousWearing = false
    private var previousLeftInEar = false
    private var previousRightInEar = false
    private var pausedByUs = false

    // Smart battery estimators — one per bud + case
    private val estimatorLeft = SmartBatteryEstimator("left", SmartBatteryEstimator.BUD_BASELINE_MINUTES)
    private val estimatorRight = SmartBatteryEstimator("right", SmartBatteryEstimator.BUD_BASELINE_MINUTES)
    private val estimatorCase = SmartBatteryEstimator("case", SmartBatteryEstimator.CASE_BASELINE_MINUTES)
    private var lastLidOpen: Boolean? = null
    private var lastPopupAt = 0L
    private var lastStaleSaveAt = 0L
    private var lastLocationCaptureAt = 0L
    private var lastRssiAt = 0L
    private var leftRssiAt = 0L
    private var rightRssiAt = 0L

    /** Signal from each bud only, taken from the bud that sent the advertisement. */
    data class BudSignals(val left: Int? = null, val right: Int? = null)
    private var lastInsertSpokenAt = 0L
    private var lastSpokenWarningAt = 0L
    private val alertTracker = BatteryAlertTracker(
        lowThreshold = LOW_BATTERY_THRESHOLD,
        lowCooldownMs = LOW_BATTERY_COOLDOWN_MS,
    )
    private val warnedBudLevels = mutableSetOf<String>()
    private var running = false

    private val earDebounce = Runnable { applyEarState() }

    private val staleCheck = object : Runnable {
        override fun run() {
            val st = lastState
            val now = System.currentTimeMillis()
            tickPlayback(now, st)
            checkStale()
            handler.postDelayed(this, CHECK_INTERVAL_MS)
        }
    }

    private var wasPlayingAudio = false

    // Sleep timer: fades the media volume over the last 30 seconds, then pauses.
    private var sleepEndsAt = 0L
    private var sleepFadeDurationMs = 30_000L
    private var sleepSavedVolume = -1
    private var sleepFading = false

    private val sleepCheck = object : Runnable {
        override fun run() {
            if (sleepEndsAt <= 0L) return
            val remaining = sleepEndsAt - System.currentTimeMillis()
            if (remaining <= 0L) {
                finishSleepTimer()
                return
            }
            _sleepRemainingMs.value = remaining
            val audio = getSystemService(android.media.AudioManager::class.java)
            if (audio != null) {
                val stream = android.media.AudioManager.STREAM_MUSIC
                if (sleepSavedVolume < 0) sleepSavedVolume = audio.getStreamVolume(stream)
                if (remaining <= sleepFadeDurationMs && sleepSavedVolume > 0) {
                    val min = if (android.os.Build.VERSION.SDK_INT >= 28) {
                        try { audio.getStreamMinVolume(stream) } catch (_: Exception) { 0 }
                    } else 0
                    val frac = (remaining.toFloat() / sleepFadeDurationMs).coerceIn(0f, 1f)
                    val target = (sleepSavedVolume * frac).toInt().coerceIn(min, sleepSavedVolume)
                    try {
                        audio.setStreamVolume(stream, target, 0)
                        sleepFading = true
                    } catch (_: Exception) {
                    }
                }
            }
            handler.postDelayed(this, 500L)
        }
    }

    private fun startSleepTimer(minutes: Int) {
        cancelSleepTimer()
        if (minutes <= 0) return
        val total = minutes * 60_000L
        sleepEndsAt = System.currentTimeMillis() + total
        sleepFadeDurationMs = minOf(30_000L, total / 2)
        _sleepRemainingMs.value = total
        handler.removeCallbacks(sleepCheck)
        handler.post(sleepCheck)
    }

    private fun cancelSleepTimer() {
        handler.removeCallbacks(sleepCheck)
        restoreSleepVolume()
        sleepEndsAt = 0L
        sleepSavedVolume = -1
        sleepFading = false
        _sleepRemainingMs.value = null
    }

    private fun finishSleepTimer() {
        MediaKeys.pause(this)
        restoreSleepVolume()
        sleepEndsAt = 0L
        sleepSavedVolume = -1
        sleepFading = false
        _sleepRemainingMs.value = null
    }

    private fun restoreSleepVolume() {
        if (!sleepFading || sleepSavedVolume < 0) return
        val audio = getSystemService(android.media.AudioManager::class.java) ?: return
        try {
            audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, sleepSavedVolume, 0)
        } catch (_: Exception) {
        }
    }

    private fun tickPlayback(now: Long, st: PodState?) {
        val btAudio = LoudSound.isBluetoothAudioConnected(this)
        val inCase = st != null && st.leftInCase && st.rightInCase
        val active = st != null && wasConnected && btAudio && !inCase && MediaKeys.isPlaying(this)
        if (active) {
            if (lastPlaybackTickAt > 0L) {
                usage.addPlaybackMs((now - lastPlaybackTickAt).coerceIn(0L, 45_000L))
            }
            lastPlaybackTickAt = now
            wasPlayingAudio = true
        } else {
            if (wasPlayingAudio && wasConnected && st?.wearingAny == true && !MediaKeys.isPlaying(this)) {
                usage.recordInterruption("Playback paused")
            }
            wasPlayingAudio = false
            lastPlaybackTickAt = 0L
        }
        if (st != null && wasConnected) {
            evaluateSmartAutoAnc(st)
        }
    }

    private fun evaluateSmartAutoAnc(state: PodState) {
        if (!prefs.smartAutoAnc) {
            autoAncReason = null
            preferredAncBeforeAuto = null
            return
        }
        val model = com.podpal.core.PodModels.byId(state.modelId)
            ?: com.podpal.core.PodModels.inferFromName(state.modelName)
        if (model?.hasAnc == false) return

        val audio = getSystemService(android.media.AudioManager::class.java)
        val inCall = audio?.mode == android.media.AudioManager.MODE_IN_CALL ||
            audio?.mode == android.media.AudioManager.MODE_IN_COMMUNICATION ||
            audio?.mode == android.media.AudioManager.MODE_RINGTONE

        val dischargingLevels = listOfNotNull(
            state.left.percent?.takeIf { !state.left.charging },
            state.right.percent?.takeIf { !state.right.charging },
        )
        val lowBattery = dischargingLevels.isNotEmpty() &&
            dischargingLevels.min() <= prefs.lowBatteryThreshold
        val oneBudOut = model?.isSingleHeadset != true &&
            state.wearingAny &&
            !state.wearingBoth

        val (targetMode, reason) = when {
            prefs.autoAncLowBatteryOff && lowBattery ->
                com.podpal.core.AncMode.OFF to "low_battery"
            prefs.autoAncOnCall && inCall && state.wearingAny ->
                com.podpal.core.AncMode.TRANSPARENCY to "call"
            prefs.autoAncOneBudOut && oneBudOut ->
                com.podpal.core.AncMode.TRANSPARENCY to "one_bud"
            else -> null to null
        }

        if (targetMode != null && reason != null) {
            if (autoAncReason == null && state.ancMode != targetMode) {
                preferredAncBeforeAuto = state.ancMode
            }
            if (state.ancMode != targetMode && autoAncReason != reason) {
                autoAncReason = reason
                aap?.setAncMode(targetMode)
            }
        } else if (autoAncReason != null) {
            val restore = preferredAncBeforeAuto
            autoAncReason = null
            preferredAncBeforeAuto = null
            if (restore != null && state.ancMode != restore) {
                aap?.setAncMode(restore)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        history = BatteryHistory(this)
        usage = UsageTracker(this)
        notifier = Notifier(this)
        Notifier.ensureChannels(this)
        registerInstantAudioModeListener()
        registerBluetoothReceiver()
    }

    /** System Bluetooth broadcasts do not reach manifest receivers on new Android, so listen here. */
    private fun registerBluetoothReceiver() {
        if (connectReceiver != null) return
        val receiver = BluetoothConnectReceiver()
        val filter = android.content.IntentFilter().apply {
            addAction(android.bluetooth.BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(android.bluetooth.BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        try {
            ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            connectReceiver = receiver
        } catch (e: Exception) {
            Log.w(TAG, "could not register Bluetooth receiver", e)
        }
    }

    private fun registerInstantAudioModeListener() {
        if (android.os.Build.VERSION.SDK_INT < 31) return
        val audio = getSystemService(android.media.AudioManager::class.java) ?: return
        val listener = android.media.AudioManager.OnModeChangedListener {
            handler.post {
                val st = lastState
                if (st != null && wasConnected) {
                    evaluateSmartAutoAnc(st)
                }
            }
        }
        audioModeListener = listener
        try {
            audio.addOnModeChangedListener(mainExecutor, listener)
        } catch (_: Exception) {
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdown()
            return START_NOT_STICKY
        }

        try {
            startForeground(Notifier.ID_MONITOR, notifier.monitor(lastState))
        } catch (e: Exception) {
            Log.w(TAG, "could not enter foreground", e)
            stopSelf()
            return START_NOT_STICKY
        }

        if (!running) {
            running = true
            prefs.monitoring = true
            startScanning()
            handler.postDelayed(staleCheck, CHECK_INTERVAL_MS)
        } else if (intent?.action == ACTION_KICK) {
            // Bluetooth just connected: keep any live BLE scan running, and wake AAP if it's sleeping.
            if (scanner == null || aap == null) {
                startScanning()
            } else {
                aap?.kick()
            }
        } else if (intent?.action == ACTION_DISCONNECT) {
            if (wasPlayingAudio) {
                usage.recordInterruption("Disconnected during playback")
            }
            wasPlayingAudio = false
            lastPlaybackTickAt = 0L
            val hadPods = wasConnected
            val address = prefs.lastConnectedAddress ?: lastState?.address
            val deviceName = lastState?.modelName ?: prefs.lastName()
            wasConnected = false
            wasAnyCharging = false
            _lastRssi.value = null
            lastRssiAt = 0L
            _budSignals.value = BudSignals()
            leftRssiAt = 0L
            rightRssiAt = 0L
            lastLocationCaptureAt = 0L
            lastLidOpen = null
            lastPopupAt = 0L
            // Left-behind alert: the pods dropped while out of the case.
            val unexpected = hadPods && lastState?.anyInCase != true
            if (unexpected && prefs.leftBehindAlert) {
                val before = prefs.locationFor(address)
                val name = prefs.customNameFor(address) ?: deviceName
                LocationSaver.capture(this, address, fresh = true) { saved ->
                    val place = saved ?: before
                    if (place != null) {
                        notifier.showDisconnectLocation(place, name)
                    }
                }
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping the app away must not stop monitoring.
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        handler.removeCallbacks(sleepCheck)
        restoreSleepVolume()
        sleepEndsAt = 0L
        _sleepRemainingMs.value = null
        instance = null
        running = false
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            val audio = getSystemService(android.media.AudioManager::class.java)
            val listener = audioModeListener as? android.media.AudioManager.OnModeChangedListener
            if (audio != null && listener != null) {
                try {
                    audio.removeOnModeChangedListener(listener)
                } catch (_: Exception) {
                }
            }
            audioModeListener = null
        }
        scanner?.stop()
        scanner = null
        aap?.stop()
        aap = null
        link?.stop()
        link = null
        speaker?.shutdown()
        speaker = null
        connectReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }
        connectReceiver = null
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startScanning() {
        if (scanner == null) {
            scanner = PodScanner(
                context = this,
                // Accept every model so the dashboard can follow whichever pair connects.
                modelFilter = { com.podpal.core.PodModels.ANY },
                onState = ::onAdvertisement,
                initialVariant = { prefs.lastScanVariant },
                onVariantLocked = { prefs.lastScanVariant = it },
            ).also { it.start() }
        }
        // Second source: the pods' direct AAP connection. On ROMs that hand a
        // bad advertisement to the app this is the only path that carries a
        // real battery percentage.
        if (aap == null) {
            aap = AapClient(
                this,
                ::onAdvertisement,
                ::onStemPress,
                onDeviceInfo = { _deviceInfo.value = it },
            ).also { it.start() }
        }
        if (link == null) {
            link = PodLink(this).also { it.start() }
        }
    }

    /**
     * Finds the bonded pair a reading belongs to. AAP already carries the
     * bonded address; BLE addresses rotate, so the classic link is used.
     */
    private fun resolveConnectedAddress(incoming: PodState): String? {
        if (incoming.rssi == 0 && incoming.address.isNotBlank()) return incoming.address
        return if (!wasConnected) link?.bondedAddress(prefs.activeDeviceAddress) else null
    }

    private fun onStemPress(pressType: Int, bud: Int) {
        if (!prefs.stemAssistant) return
        if (pressType != prefs.stemTriggerType) return
        handler.post {
            wakeAssistant()
        }
    }

    private fun wakeAssistant() {
        val candidates = listOf(
            Intent(Intent.ACTION_VOICE_COMMAND),
            Intent(Intent.ACTION_ASSIST),
        )
        for (intent in candidates) {
            try {
                startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {
            }
        }
    }

    private fun applyStemConfig() {
        val mask = if (!prefs.stemAssistant) {
            0x00
        } else when (prefs.stemTriggerType) {
            AapClient.STEM_LONG -> 0x08
            else -> 0x04 // Triple press
        }
        aap?.setStemConfig(mask)
    }

    private fun onAdvertisement(incoming: PodState) {
        if (incoming.rssi != 0) {
            aap?.updatePrimaryIsLeft(incoming.primaryIsLeft)
        }
        val previous = lastState
        val state = mergeStates(previous, incoming)
        lastState = state
        _state.value = state
        if (incoming.rssi != 0) {
            _lastRssi.value = incoming.rssi
            lastRssiAt = state.updatedAt
            // The bud that advertises is the primary one; the case advertises alone.
            if (!incoming.bleFromCase) {
                if (incoming.primaryIsLeft) {
                    leftRssiAt = state.updatedAt
                    _budSignals.value = _budSignals.value.copy(left = incoming.rssi)
                } else {
                    rightRssiAt = state.updatedAt
                    _budSignals.value = _budSignals.value.copy(right = incoming.rssi)
                }
            }
        }

        // Keep each pair's graph, insights and last readings separate.
        resolveConnectedAddress(incoming)?.let { prefs.lastConnectedAddress = it }

        // Follow the model of the connected pods automatically.
        val detectedModelId = state.modelId.takeIf { it != com.podpal.core.PodModels.ANY }
            ?: com.podpal.core.PodModels.inferFromName(state.modelName)?.id
        if (detectedModelId != null && prefs.modelId != detectedModelId) {
            prefs.modelId = detectedModelId
        }

        prefs.saveState(state)
        history.record(state)
        usage.recordBatterySample(state)
        notifier.updateMonitor(state)
        PodWidgetProvider.refreshAll(this)
        PodTileService.requestUpdate(this)

        val now = state.updatedAt
        if (!wasConnected) {
            wasConnected = true
            if (LocationSaver.canCapture(this)) {
                lastLocationCaptureAt = now
                LocationSaver.capture(this, prefs.lastConnectedAddress ?: prefs.activeDeviceAddress)
            } else {
                // Do not wait 5 minutes after location is switched on.
                lastLocationCaptureAt = 0L
            }
            usage.recordConnection(true, state.modelName)
            applyStemConfig()
            if (prefs.casePopup && now - lastPopupAt >= POPUP_COOLDOWN_MS) {
                lastPopupAt = now
                showCasePopup(state)
            }
        }
        val anyChg = state.left.charging || state.right.charging || state.caseBattery.charging
        if (anyChg && !wasAnyCharging) {
            usage.recordChargingChange(
                when {
                    state.caseBattery.charging -> "Case charging (${state.caseBattery.text()})"
                    else -> "Buds charging (${state.left.text()} / ${state.right.text()})"
                },
            )
        }
        wasAnyCharging = anyChg

        tickPlayback(now, state)

        // Feed smart battery estimators (only while not charging)
        if (!state.left.charging) state.left.percent?.let { estimatorLeft.record(it, now) }
            else estimatorLeft.reset()
        if (!state.right.charging) state.right.percent?.let { estimatorRight.record(it, now) }
            else estimatorRight.reset()
        if (!state.caseBattery.charging) state.caseBattery.percent?.let { estimatorCase.record(it, now) }
            else estimatorCase.reset()

        scheduleEarCheck()
        evaluateSmartAutoAnc(state)
        handleLid(state, previous)
        checkLowBattery(state)
        recordDeepDrop(state)
        checkCaseCharging(state)
        checkSpokenLevels(state)
    }

    /**
     * Merges BLE advertisements ([PodScanner]) and direct L2CAP ([AapClient])
     * so neither source wipes out readings the other doesn't carry (e.g. AAP
     * omits case battery while buds are in ear, whereas BLE carries case battery
     * & charging in 10% steps).
     */
    private fun mergeStates(previous: PodState?, incoming: PodState): PodState {
        if (previous == null) return incoming
        val isBle = incoming.rssi != 0
        val prevRecent = (incoming.updatedAt - previous.updatedAt) < 120_000L

        val rawLeft = when {
            incoming.left.percent == null && !incoming.left.charging && prevRecent -> previous.left
            isBle && prevRecent && previous.rssi == 0 && previous.left.percent != null -> previous.left
            else -> incoming.left
        }
        val left = if (incoming.leftInEar) rawLeft.copy(charging = false) else rawLeft

        val rawRight = when {
            incoming.right.percent == null && !incoming.right.charging && prevRecent -> previous.right
            isBle && prevRecent && previous.rssi == 0 && previous.right.percent != null -> previous.right
            else -> incoming.right
        }
        val right = if (incoming.rightInEar) rawRight.copy(charging = false) else rawRight

        val caseBattery = when {
            incoming.caseBattery.percent == null && !incoming.caseBattery.charging ->
                if (prevRecent) previous.caseBattery else previous.caseBattery.copy(charging = false)
            incoming.caseBattery.percent == null && previous.caseBattery.percent != null ->
                incoming.caseBattery.copy(percent = previous.caseBattery.percent)
            else -> incoming.caseBattery
        }
        val lidOpen = incoming.lidOpen ?: previous.lidOpen
        val modelId = if (incoming.modelId != 0) incoming.modelId else previous.modelId
        val modelName = when {
            isBle && previous.rssi == 0 && previous.modelName.isNotBlank() -> previous.modelName
            incoming.modelName.isNotBlank() -> incoming.modelName
            else -> previous.modelName
        }
        val colorCode = if (incoming.colorCode >= 0) incoming.colorCode else previous.colorCode
        // A BLE advertisement has a rotating address; keep the bonded address
        // that the AAP session reported for the same pair.
        val address = when {
            isBle && previous.rssi == 0 && previous.address.isNotBlank() -> previous.address
            incoming.address.isNotBlank() -> incoming.address
            else -> previous.address
        }

        return incoming.copy(
            modelId = modelId,
            modelName = modelName,
            address = address,
            left = left,
            right = right,
            caseBattery = caseBattery,
            lidOpen = lidOpen,
            colorCode = colorCode,
        )
    }

    private fun scheduleEarCheck() {
        handler.removeCallbacks(earDebounce)
        handler.postDelayed(earDebounce, EAR_DEBOUNCE_MS)
    }

    /** Debounced so one pod briefly dropping out does not pause your music. */
    private fun applyEarState() {
        val state = lastState ?: return
        val wearing = state.wearingAny
        val wearingChanged = wearing != previousWearing
        val budRemoved = (previousLeftInEar && !state.leftInEar) || (previousRightInEar && !state.rightInEar)
        val budInserted = (!previousLeftInEar && state.leftInEar) || (!previousRightInEar && state.rightInEar)

        previousWearing = wearing
        previousLeftInEar = state.leftInEar
        previousRightInEar = state.rightInEar

        // Auto ear-pause & interruption tracking: pause when a bud is taken out; resume when put back.
        if (budRemoved && (MediaKeys.isPlaying(this) || wasPlayingAudio)) {
            usage.recordInterruption("Paused · bud removed")
        }
        if (prefs.autoPause) {
            if (budRemoved && MediaKeys.isPlaying(this)) {
                MediaKeys.pause(this)
                pausedByUs = true
            } else if (budInserted && pausedByUs) {
                MediaKeys.play(this)
                pausedByUs = false
            }
        } else {
            pausedByUs = false
        }

        if (wearingChanged && wearing) {
            speakBatteryOnInsert(state)
        }
    }

    private fun speakBatteryOnInsert(state: PodState) {
        if (!prefs.speakOnInsert) return
        val now = System.currentTimeMillis()
        if (now - lastInsertSpokenAt < INSERT_SPEECH_COOLDOWN_MS) return
        lastInsertSpokenAt = now
        speak(batterySentence(state))
    }

    private fun batterySentence(state: PodState): String {
        val parts = mutableListOf<String>()
        state.left.percent?.let { parts += "left $it percent" }
        state.right.percent?.let { parts += "right $it percent" }
        state.caseBattery.percent?.let { parts += "case $it percent" }
        if (parts.isEmpty()) return "AirPods battery unknown"
        return parts.joinToString(", ").replaceFirstChar { it.uppercase() }
    }

    private fun checkSpokenLevels(state: PodState) {
        if (!prefs.speakLowBattery) return

        // Clear the memory of warnings once both buds are healthy again.
        val left = state.left.percent ?: 100
        val right = state.right.percent ?: 100
        if (left > 20 && right > 20) warnedBudLevels.clear()

        val now = System.currentTimeMillis()
        if (now - lastSpokenWarningAt < WARNING_SPEECH_COOLDOWN_MS) return

        for ((label, percent) in listOf("Left" to state.left.percent, "Right" to state.right.percent)) {
            if (percent == null) continue
            val key = when {
                percent <= 10 -> "$label-10"
                percent <= 20 -> "$label-20"
                else -> continue
            }
            if (!warnedBudLevels.add(key)) continue
            lastSpokenWarningAt = now
            speak("$label bud at $percent percent")
            return
        }
    }

    private fun checkCaseCharging(state: PodState) {
        if (!prefs.caseFullAlert) return
        if (alertTracker.evaluateCaseFull(state)) {
            notifier.showCaseFull()
        }
    }

    private fun handleLid(state: PodState, previous: PodState?) {
        val open = state.lidOpen ?: return
        val wasOpen = lastLidOpen
        lastLidOpen = open

        if (!open || wasOpen != false) return
        if (!prefs.casePopup) return

        val now = System.currentTimeMillis()
        if (now - lastPopupAt < POPUP_COOLDOWN_MS) return
        lastPopupAt = now

        showCasePopup(state)
    }

    private fun showCasePopup(state: PodState) {
        // Drawing a real card over other apps needs the overlay grant; without it
        // we fall back to a heads-up notification, which always works.
        if (Settings.canDrawOverlays(this)) {
            val intent = Intent(this, PopupActivity::class.java)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION,
                )
            try {
                startActivity(intent)
                return
            } catch (e: Exception) {
                Log.w(TAG, "popup activity refused", e)
            }
        }
        notifier.showCasePopup(state)
    }

    private fun checkLowBattery(state: PodState) {
        if (!prefs.lowBatteryAlert) return
        val items = alertTracker.evaluateLowBattery(
            state = state,
            nowMs = System.currentTimeMillis(),
            threshold = prefs.lowBatteryThreshold,
        )
        for (item in items) {
            val id = when (item.label) {
                "Right AirPod" -> Notifier.ID_LOW_RIGHT
                "Charging case" -> Notifier.ID_LOW_CASE
                else -> Notifier.ID_LOW
            }
            notifier.showLowBattery(state, "${item.label} at ${item.percent}%", id)
        }
    }

    /**
     * Feeds the 10-day health card: a bud below 20% while out of the case is a
     * deep discharge, which is what ages the cells fastest.
     */
    private fun recordDeepDrop(state: PodState) {
        val low = listOfNotNull(
            state.left.percent?.takeIf { !state.left.charging && !state.leftInCase },
            state.right.percent?.takeIf { !state.right.charging && !state.rightInCase },
        ).minOrNull() ?: return
        usage.recordDeepDrop(low)
    }

    private fun speak(text: String) {
        if (speaker == null) speaker = Speaker(this)
        speaker?.say(text)
    }

    /**
     * Keeps the last seen place fresh while the pods are around, and saves
     * once more when they go quiet. There is no age limit on this save.
     */
    private fun checkStale() {
        val now = System.currentTimeMillis()
        if (_lastRssi.value != null && now - lastRssiAt > RSSI_STALE_MS) _lastRssi.value = null
        val buds = _budSignals.value
        var nextBuds = buds
        if (buds.left != null && now - leftRssiAt > RSSI_STALE_MS) {
            nextBuds = nextBuds.copy(left = null)
            leftRssiAt = 0L
        }
        if (buds.right != null && now - rightRssiAt > RSSI_STALE_MS) {
            nextBuds = nextBuds.copy(right = null)
            rightRssiAt = 0L
        }
        if (nextBuds != buds) _budSignals.value = nextBuds
        val address = prefs.lastConnectedAddress ?: prefs.activeDeviceAddress
        if (lastState != null && wasConnected &&
            now - lastLocationCaptureAt >= LOCATION_REFRESH_MS &&
            LocationSaver.canCapture(this)
        ) {
            lastLocationCaptureAt = now
            LocationSaver.capture(this, address)
        }
        val seen = prefs.lastSeen()
        if (seen == 0L) return
        val silentFor = now - seen
        if (silentFor < STALE_AFTER_MS) return
        if (lastStaleSaveAt >= seen) return

        lastStaleSaveAt = seen
        LocationSaver.capture(this, address)
    }

    private fun isNewPlace(before: SavedLocation?, after: SavedLocation): Boolean =
        before == null || Prefs.distanceMeters(before, after) >= NEW_PLACE_METERS

    private fun shutdown() {
        cancelSleepTimer()
        prefs.monitoring = false
        running = false
        handler.removeCallbacksAndMessages(null)
        scanner?.stop()
        scanner = null
        link?.stop()
        link = null
        speaker?.shutdown()
        speaker = null
        _state.value = null
        _lastRssi.value = null
        _budSignals.value = BudSignals()
        leftRssiAt = 0L
        rightRssiAt = 0L
        lastRssiAt = 0L
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        private const val TAG = "PodMonitor"
        private var instance: PodMonitorService? = null

        fun setAncMode(mode: com.podpal.core.AncMode) {
            instance?.autoAncReason = null
            instance?.preferredAncBeforeAuto = mode
            instance?.aap?.setAncMode(mode)
        }

        fun syncStemConfig() {
            instance?.applyStemConfig()
        }

        fun switchDeviceProfile() {
            instance?.aap?.switchDevice()
        }

        fun recheckAlerts() {
            val svc = instance ?: return
            val st = svc.lastState ?: return
            svc.checkLowBattery(st)
            svc.checkCaseCharging(st)
        }

        /** Sets a sleep timer in minutes. 0 turns it off. False when the service is not running. */
        fun setSleepTimer(context: Context, minutes: Int): Boolean {
            val svc = instance ?: return false
            svc.startSleepTimer(minutes)
            return true
        }

        val sleepRemainingMs: StateFlow<Long?>
            get() = _sleepRemainingMs.asStateFlow()

        /**
         * Dual-Device Quick Switch: pulls classic A2DP + HFP audio back
         * to this phone from a laptop/iPad in 1 tap.
         */
        fun quickSwitchToPhone(context: Context, onResult: ((Boolean) -> Unit)? = null) {
            val appCtx = context.applicationContext
            val link = PodLink(appCtx)
            link.start()
            val h = Handler(Looper.getMainLooper())
            h.postDelayed(
                {
                    val device = link.bondedPods()
                    val ok = if (device != null) link.requestConnect(device) else false
                    if (ok) {
                        UsageTracker(appCtx).recordQuickSwitch(device?.readableName() ?: "AirPods")
                    }
                    onResult?.invoke(ok)
                    h.postDelayed({ link.stop() }, 2_000L)
                },
                450L,
            )
        }

        fun leftEstimate(percent: Int?): String? =
            percent?.let { instance?.estimatorLeft?.estimate(it) }

        fun rightEstimate(percent: Int?): String? =
            percent?.let { instance?.estimatorRight?.estimate(it) }

        fun caseEstimate(percent: Int?): String? =
            percent?.let { instance?.estimatorCase?.estimate(it) }

        const val EAR_DEBOUNCE_MS = 400L
        const val STALE_AFTER_MS = 120_000L
        const val RSSI_STALE_MS = 15_000L
        const val LOCATION_REFRESH_MS = 5 * 60 * 1000L
        const val NEW_PLACE_METERS = 150.0
        const val POPUP_COOLDOWN_MS = 30_000L
        const val CHECK_INTERVAL_MS = 10_000L
        const val LOW_BATTERY_COOLDOWN_MS = 30 * 60 * 1000L
        const val LOW_BATTERY_THRESHOLD = 20
        const val CASE_LOW_THRESHOLD = 15
        const val CASE_LOW_COOLDOWN_MS = 30 * 60 * 1000L
        const val INSERT_SPEECH_COOLDOWN_MS = 30_000L
        const val WARNING_SPEECH_COOLDOWN_MS = 120_000L

        const val ACTION_START = "com.podpal.action.START"
        const val ACTION_STOP = "com.podpal.action.STOP"
        const val ACTION_KICK = "com.podpal.action.KICK"
        const val ACTION_DISCONNECT = "com.podpal.action.DISCONNECT"

        private val _state = MutableStateFlow<PodState?>(null)
        val state: StateFlow<PodState?> = _state.asStateFlow()

        private val _lastRssi = MutableStateFlow<Int?>(null)
        val lastRssi: StateFlow<Int?> = _lastRssi.asStateFlow()

        private val _budSignals = MutableStateFlow(BudSignals())
        val budSignals: StateFlow<BudSignals> = _budSignals.asStateFlow()

        private val _deviceInfo = MutableStateFlow<PodDeviceInfo?>(null)
        val deviceInfo: StateFlow<PodDeviceInfo?> = _deviceInfo.asStateFlow()

        private val _sleepRemainingMs = MutableStateFlow<Long?>(null)

        fun start(context: Context) {
            val intent = Intent(context, PodMonitorService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun kick(context: Context) {
            val intent = Intent(context, PodMonitorService::class.java).setAction(ACTION_KICK)
            ContextCompat.startForegroundService(context, intent)
        }

        fun disconnect(context: Context) {
            if (instance == null) return
            val intent = Intent(context, PodMonitorService::class.java).setAction(ACTION_DISCONNECT)
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            context.startService(Intent(context, PodMonitorService::class.java).setAction(ACTION_STOP))
        }
    }
}
