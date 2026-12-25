package com.podpal.ui

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.snackbar.Snackbar
import com.podpal.R
import com.podpal.core.PodColors
import com.podpal.core.PodModels
import com.podpal.core.PodState
import com.podpal.data.Prefs
import com.podpal.databinding.ActivitySoundTestBinding
import com.podpal.service.PodMonitorService
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Apple-style Pods Sound & Fit Tester with animated acoustic ripples:
 * 1) Stereo Channel Sweep (Left -> Right -> Both)
 * 2) Ear Tip Fit & Bass Seal Tone
 * 3) 165 Hz Speaker Mesh Clean / Water Eject Pulse
 */
class SoundTestActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySoundTestBinding
    private lateinit var prefs: Prefs
    private lateinit var audioManager: AudioManager
    private val handler = Handler(Looper.getMainLooper())
    private val iosSpring = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    @Volatile
    private var playing = false
    private var audioThread: Thread? = null
    private var activeTrack: AudioTrack? = null
    private var rippleAnim: AnimatorSet? = null

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            if (!playing && hasBluetoothAudioOutput()) {
                runOnUiThread { showReadyState() }
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            if (!hasBluetoothAudioOutput()) {
                runOnUiThread {
                    if (playing) {
                        stopAudio()
                        showNotConnectedError(showSnackbar = true, disconnectedMidTest = true)
                    } else {
                        showNotConnectedError(showSnackbar = false, disconnectedMidTest = false)
                    }
                }
            }
        }
    }

    private enum class Channel { LEFT, RIGHT, BOTH }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySoundTestBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = Prefs(this)
        audioManager = getSystemService(AudioManager::class.java)

        binding.toolbar.setNavigationOnClickListener {
            Haptics.tick(it)
            finish()
        }

        bindModelArtwork()

        binding.cardStereoTest.setOnClickListener {
            Haptics.tap(it)
            startStereoSweep()
        }
        binding.cardFitTest.setOnClickListener {
            Haptics.tap(it)
            startFitSweep()
        }
        binding.cardEjectTest.setOnClickListener {
            Haptics.tap(it)
            startMeshCleanPulse()
        }
        binding.btnStopTest.setOnClickListener {
            Haptics.tick(it)
            stopAudio()
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                PodMonitorService.state.collect { renderSensorBadges(it) }
            }
        }

        if (!hasBluetoothAudioOutput()) {
            showNotConnectedError(showSnackbar = false, disconnectedMidTest = false)
        }
    }

    override fun onStart() {
        super.onStart()
        audioManager.registerAudioDeviceCallback(audioDeviceCallback, handler)
        if (!playing && !hasBluetoothAudioOutput()) {
            showNotConnectedError(showSnackbar = false, disconnectedMidTest = false)
        } else if (!playing && hasBluetoothAudioOutput()) {
            showReadyState()
        }
    }

    override fun onStop() {
        audioManager.unregisterAudioDeviceCallback(audioDeviceCallback)
        super.onStop()
    }

    private fun hasBluetoothAudioOutput(): Boolean {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.any { dev ->
            dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && (
                    dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        dev.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                    ))
        }
    }

    private fun requireBluetoothAudio(): Boolean {
        if (hasBluetoothAudioOutput()) return true
        stopAudio()
        showNotConnectedError(showSnackbar = true, disconnectedMidTest = false)
        return false
    }

    private fun showReadyState() {
        binding.tvTestState.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
        binding.tvTestState.text = "Ready to Test"
        binding.tvTestSubtitle.text = "Put your AirPods in ear and tap a test below"
    }

    private fun showNotConnectedError(showSnackbar: Boolean, disconnectedMidTest: Boolean) {
        val title = if (disconnectedMidTest) "AirPods Disconnected" else "AirPods Not Connected"
        val message = if (disconnectedMidTest) {
            "Test stopped because your AirPods disconnected"
        } else {
            "Connect your AirPods via Bluetooth to run this test"
        }
        binding.tvTestState.setTextColor(ContextCompat.getColor(this, R.color.apple_red))
        binding.tvTestState.text = title
        binding.tvTestSubtitle.text = message
        if (showSnackbar) {
            showStyledAlert(if (disconnectedMidTest) "AirPods disconnected" else "Connect your AirPods via Bluetooth")
        }
    }

    private fun showStyledAlert(text: String) {
        val dotColor = ContextCompat.getColor(this, R.color.apple_red)
        val styled = SpannableStringBuilder("●  ").apply {
            setSpan(ForegroundColorSpan(dotColor), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append(text)
        }
        val snackbar = Snackbar.make(binding.root, styled, Snackbar.LENGTH_SHORT)
        val view = snackbar.view
        view.backgroundTintList = null
        view.background = ContextCompat.getDrawable(this, R.drawable.bg_status_toast)
        view.elevation = 10f * resources.displayMetrics.density
        val padH = (18 * resources.displayMetrics.density).toInt()
        val padV = (4 * resources.displayMetrics.density).toInt()
        view.setPadding(padH, padV, padH, padV)

        (view.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
            val margin = (20 * resources.displayMetrics.density).toInt()
            lp.setMargins(margin, 0, margin, margin)
            view.layoutParams = lp
        }

        view.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)?.apply {
            setTextColor(ContextCompat.getColor(this@SoundTestActivity, R.color.toast_text))
            textSize = 13.5f
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            fontFeatureSettings = "tnum"
        }
        snackbar.show()
    }

    private fun bindModelArtwork() {
        val st = PodMonitorService.state.value
        val modelId = st?.modelId?.takeIf { it != PodModels.ANY } ?: prefs.modelId
        val model = PodModels.byId(modelId) ?: PodModels.inferFromName(st?.modelName ?: prefs.lastName())
        val isSingle = model?.isSingleHeadset == true

        binding.stageDual.visibility = if (isSingle) View.GONE else View.VISIBLE
        binding.stageSingle.visibility = if (isSingle) View.VISIBLE else View.GONE

        if (isSingle) {
            binding.ivTestSingle.setImageResource(model?.singleIcon ?: R.drawable.pod_max)
            val color = st?.colorCode?.takeIf { it >= 0 } ?: prefs.lastColor()
            PodColors.applyHeadsetTint(binding.ivTestSingle, model, color)
        } else {
            binding.ivTestLeft.setImageResource(model?.leftIcon ?: R.drawable.pod_pro_left)
            binding.ivTestRight.setImageResource(model?.rightIcon ?: R.drawable.pod_pro_right)
        }
    }

    private fun startStereoSweep() {
        if (!requireBluetoothAudio()) return
        stopAudio()
        playing = true
        binding.btnStopTest.isEnabled = true

        audioThread = Thread {
            try {
                // Phase 1: Left chime
                runOnUiThread {
                    binding.tvTestState.text = "Testing Left Earbud…"
                    binding.tvTestSubtitle.text = "Listen for the warm chime on the left"
                    animateChannel(Channel.LEFT)
                }
                playChime(durationMs = 1500, freqs = doubleArrayOf(523.25, 659.25, 783.99), leftGain = 1f, rightGain = 0f)
                if (!playing) return@Thread

                // Phase 2: Right chime
                runOnUiThread {
                    binding.tvTestState.text = "Testing Right Earbud…"
                    binding.tvTestSubtitle.text = "Listen for the warm chime on the right"
                    animateChannel(Channel.RIGHT)
                }
                playChime(durationMs = 1500, freqs = doubleArrayOf(587.33, 739.99, 880.0), leftGain = 0f, rightGain = 1f)
                if (!playing) return@Thread

                // Phase 3: Both stereo
                runOnUiThread {
                    binding.tvTestState.text = "Testing Stereo Balance…"
                    binding.tvTestSubtitle.text = "Both channels should sound centered"
                    animateChannel(Channel.BOTH)
                }
                playChime(durationMs = 1800, freqs = doubleArrayOf(523.25, 659.25, 783.99, 1046.5), leftGain = 0.85f, rightGain = 0.85f)
            } finally {
                runOnUiThread {
                    if (playing) {
                        stopAudio()
                        binding.tvTestState.text = "Stereo Test Complete"
                        binding.tvTestSubtitle.text = "Both channels played cleanly"
                    }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    private fun startFitSweep() {
        if (!requireBluetoothAudio()) return
        stopAudio()
        val st = PodMonitorService.state.value
        val model = PodModels.byId(st?.modelId ?: prefs.modelId)
        val isSingle = model?.isSingleHeadset == true
        if (st != null && !isSingle && (!st.leftInEar || !st.rightInEar)) {
            renderSensorBadges(st)
            binding.tvTestState.text = "Place Both Buds in Ear"
            binding.tvTestSubtitle.text = "Optical sensor shows a bud is not seated in your ear"
            return
        }

        playing = true
        renderSensorBadges(st)
        binding.pbTestProgress.visibility = View.VISIBLE
        binding.pbTestProgress.setProgressCompat(0, false)
        binding.btnStopTest.isEnabled = true

        audioThread = Thread {
            try {
                runOnUiThread {
                    binding.tvTestState.text = "Checking Left Sub-Bass…"
                    binding.tvTestSubtitle.text = "Listen for deep, full bass on the Left"
                    binding.pbTestProgress.setProgressCompat(25, true)
                    animateChannel(Channel.LEFT)
                }
                playSweep(durationMs = 2000, startHz = 75.0, endHz = 220.0, leftGain = 0.95f, rightGain = 0f)
                if (!playing) return@Thread

                runOnUiThread {
                    binding.tvTestState.text = "Checking Right Sub-Bass…"
                    binding.tvTestSubtitle.text = "Compare bass fullness on the Right"
                    binding.pbTestProgress.setProgressCompat(60, true)
                    animateChannel(Channel.RIGHT)
                }
                playSweep(durationMs = 2000, startHz = 75.0, endHz = 220.0, leftGain = 0f, rightGain = 0.95f)
                if (!playing) return@Thread

                runOnUiThread {
                    binding.tvTestState.text = "Checking Stereo Bass…"
                    binding.tvTestSubtitle.text = "Both sides should sound equally full"
                    binding.pbTestProgress.setProgressCompat(90, true)
                    animateChannel(Channel.BOTH)
                }
                playChime(durationMs = 1400, freqs = doubleArrayOf(110.0, 220.0, 330.0), leftGain = 0.85f, rightGain = 0.85f)
            } finally {
                runOnUiThread {
                    if (playing) {
                        stopAudio()
                        val latest = PodMonitorService.state.value
                        renderSensorBadges(latest)
                        binding.tvTestState.text = "Sub-Bass Sweep Complete"
                        binding.tvTestSubtitle.text = "If one side sounded quieter or hollow, adjust that ear tip (Android cannot read Apple's internal ear-canal mic)."
                    }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    private fun renderSensorBadges(state: PodState?) {
        val model = PodModels.byId(state?.modelId ?: prefs.modelId)
        if (model?.isSingleHeadset == true || state == null) {
            binding.fitResultRow.visibility = View.GONE
            return
        }
        binding.fitResultRow.visibility = View.VISIBLE
        val green = ContextCompat.getColor(this, R.color.apple_green)
        val orange = ContextCompat.getColor(this, R.color.apple_orange)

        binding.tvLeftFitBadge.text = if (state.leftInEar) "L · Seated" else "L · Not Seated"
        binding.tvLeftFitBadge.setTextColor(if (state.leftInEar) green else orange)
        binding.tvRightFitBadge.text = if (state.rightInEar) "R · Seated" else "R · Not Seated"
        binding.tvRightFitBadge.setTextColor(if (state.rightInEar) green else orange)
    }

    private fun startMeshCleanPulse() {
        if (!requireBluetoothAudio()) return
        stopAudio()
        playing = true
        binding.fitResultRow.visibility = View.GONE
        binding.pbTestProgress.visibility = View.VISIBLE
        binding.pbTestProgress.setProgressCompat(0, false)
        binding.btnStopTest.isEnabled = true
        animateChannel(Channel.BOTH)

        val totalPulses = 18
        audioThread = Thread {
            try {
                for (step in 0 until totalPulses) {
                    if (!playing) return@Thread
                    val remaining = totalPulses - step
                    val pct = ((step + 1) * 100) / totalPulses
                    runOnUiThread {
                        binding.tvTestState.text = "Cleaning Speaker Mesh… ${remaining}s"
                        binding.tvTestSubtitle.text = "Hold buds grille-down while high-excursion 165 Hz pulses run"
                        binding.pbTestProgress.setProgressCompat(pct, true)
                    }
                    playMeshPulse(durationMs = 850, baseHz = 165.0)
                    Thread.sleep(150)
                }
            } catch (_: InterruptedException) {
            } finally {
                runOnUiThread {
                    if (playing) {
                        stopAudio()
                        binding.tvTestState.text = "Mesh Clean Complete"
                        binding.tvTestSubtitle.text = "18-second acoustic purge finished. Wipe grilles gently with a dry cloth."
                    }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    /** High-displacement harmonic-rich 165 Hz pulse for dislodging moisture & lint. */
    private fun playMeshPulse(durationMs: Int, baseHz: Double) {
        val sampleRate = 44100
        val count = (sampleRate * durationMs) / 1000
        val pcm = ShortArray(count * 2)
        val fadeSamples = (sampleRate * 0.03).toInt().coerceAtLeast(1)

        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            val raw = sin(2.0 * PI * baseHz * t) +
                0.45 * sin(2.0 * PI * (baseHz * 2.0) * t) +
                0.20 * sin(2.0 * PI * (baseHz * 3.0) * t)
            val shaped = tanh(raw * 1.6)
            val env = when {
                i < fadeSamples -> i.toDouble() / fadeSamples
                i > count - fadeSamples -> (count - i).toDouble() / fadeSamples
                else -> 1.0
            }
            val val16 = (shaped * env * 28000.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            pcm[i * 2] = val16
            pcm[i * 2 + 1] = val16
        }
        writePcm(sampleRate, pcm)
    }

    private fun animateChannel(channel: Channel) {
        rippleAnim?.cancel()
        val set = AnimatorSet()
        val anims = mutableListOf<ObjectAnimator>()

        fun pulsePair(outer: View, inner: View, pod: View) {
            outer.scaleX = 0.65f; outer.scaleY = 0.65f; outer.alpha = 0.85f
            inner.scaleX = 0.72f; inner.scaleY = 0.72f; inner.alpha = 0.95f
            val decel = DecelerateInterpolator()

            anims += ObjectAnimator.ofFloat(outer, View.SCALE_X, 0.65f, 1.18f).apply {
                duration = 900L; repeatCount = ObjectAnimator.INFINITE; interpolator = decel
            }
            anims += ObjectAnimator.ofFloat(outer, View.SCALE_Y, 0.65f, 1.18f).apply {
                duration = 900L; repeatCount = ObjectAnimator.INFINITE; interpolator = decel
            }
            anims += ObjectAnimator.ofFloat(outer, View.ALPHA, 0.85f, 0f).apply {
                duration = 900L; repeatCount = ObjectAnimator.INFINITE; interpolator = decel
            }
            anims += ObjectAnimator.ofFloat(inner, View.SCALE_X, 0.72f, 1.08f).apply {
                duration = 900L; startDelay = 180L; repeatCount = ObjectAnimator.INFINITE; interpolator = decel
            }
            anims += ObjectAnimator.ofFloat(inner, View.SCALE_Y, 0.72f, 1.08f).apply {
                duration = 900L; startDelay = 180L; repeatCount = ObjectAnimator.INFINITE; interpolator = decel
            }
            anims += ObjectAnimator.ofFloat(inner, View.ALPHA, 0.95f, 0f).apply {
                duration = 900L; startDelay = 180L; repeatCount = ObjectAnimator.INFINITE; interpolator = decel
            }
            anims += ObjectAnimator.ofFloat(pod, View.SCALE_X, 1f, 1.08f, 1f).apply {
                duration = 700L; repeatCount = ObjectAnimator.INFINITE; interpolator = iosSpring
            }
            anims += ObjectAnimator.ofFloat(pod, View.SCALE_Y, 1f, 1.08f, 1f).apply {
                duration = 700L; repeatCount = ObjectAnimator.INFINITE; interpolator = iosSpring
            }
        }

        if (binding.stageSingle.visibility == View.VISIBLE) {
            pulsePair(binding.rippleSingleOuter, binding.rippleSingleInner, binding.ivTestSingle)
        } else {
            resetRipples()
            if (channel == Channel.LEFT || channel == Channel.BOTH) {
                pulsePair(binding.rippleLeftOuter, binding.rippleLeftInner, binding.ivTestLeft)
            } else {
                binding.ivTestLeft.alpha = 0.45f
            }
            if (channel == Channel.RIGHT || channel == Channel.BOTH) {
                pulsePair(binding.rippleRightOuter, binding.rippleRightInner, binding.ivTestRight)
            } else {
                binding.ivTestRight.alpha = 0.45f
            }
        }
        set.playTogether(anims.toList())
        set.start()
        rippleAnim = set
    }

    private fun resetRipples() {
        listOf(
            binding.rippleLeftOuter, binding.rippleLeftInner,
            binding.rippleRightOuter, binding.rippleRightInner,
            binding.rippleSingleOuter, binding.rippleSingleInner,
        ).forEach {
            it.alpha = 0f
            it.scaleX = 1f
            it.scaleY = 1f
        }
        listOf(binding.ivTestLeft, binding.ivTestRight, binding.ivTestSingle).forEach {
            it.alpha = 1f
            it.scaleX = 1f
            it.scaleY = 1f
        }
    }

    private fun playChime(durationMs: Int, freqs: DoubleArray, leftGain: Float, rightGain: Float) {
        val sampleRate = 44100
        val count = (sampleRate * durationMs) / 1000
        val pcm = ShortArray(count * 2)
        val fadeSamples = (sampleRate * 0.04).toInt().coerceAtLeast(1)

        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            var sample = 0.0
            for (f in freqs) {
                sample += sin(2.0 * PI * f * t)
            }
            sample /= freqs.size
            val env = when {
                i < fadeSamples -> i.toDouble() / fadeSamples
                i > count - fadeSamples -> (count - i).toDouble() / fadeSamples
                else -> 1.0
            }
            val val16 = (sample * env * 18000.0)
            pcm[i * 2] = (val16 * leftGain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            pcm[i * 2 + 1] = (val16 * rightGain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        writePcm(sampleRate, pcm)
    }

    private fun playSweep(durationMs: Int, startHz: Double, endHz: Double, leftGain: Float, rightGain: Float) {
        val sampleRate = 44100
        val count = (sampleRate * durationMs) / 1000
        val pcm = ShortArray(count * 2)
        val fadeSamples = (sampleRate * 0.05).toInt().coerceAtLeast(1)
        var phase = 0.0

        for (i in 0 until count) {
            val progress = i.toDouble() / count
            val freq = startHz + (endHz - startHz) * progress
            phase += 2.0 * PI * freq / sampleRate
            val env = when {
                i < fadeSamples -> i.toDouble() / fadeSamples
                i > count - fadeSamples -> (count - i).toDouble() / fadeSamples
                else -> 1.0
            }
            val val16 = (sin(phase) * env * 16000.0)
            pcm[i * 2] = (val16 * leftGain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            pcm[i * 2 + 1] = (val16 * rightGain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        writePcm(sampleRate, pcm)
    }

    private fun writePcm(sampleRate: Int, pcm: ShortArray) {
        if (!playing) return
        val bufBytes = pcm.size * 2
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build(),
            )
            .setBufferSizeInBytes(bufBytes.coerceAtLeast(AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)))
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        activeTrack = track
        track.write(pcm, 0, pcm.size)
        track.play()
        val sleepMs = (pcm.size / 2L) * 1000L / sampleRate
        val deadline = System.currentTimeMillis() + sleepMs
        while (playing && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(50)
            } catch (_: InterruptedException) {
                break
            }
        }
        try {
            track.stop()
            track.release()
        } catch (_: Exception) {
        }
        if (activeTrack === track) activeTrack = null
    }

    private fun stopAudio() {
        playing = false
        try {
            activeTrack?.pause()
            activeTrack?.flush()
            activeTrack?.release()
        } catch (_: Exception) {
        }
        activeTrack = null
        audioThread?.interrupt()
        audioThread = null
        rippleAnim?.cancel()
        rippleAnim = null
        resetRipples()
        binding.pbTestProgress.visibility = View.GONE
        binding.btnStopTest.isEnabled = false
        showReadyState()
    }

    override fun onPause() {
        stopAudio()
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        stopAudio()
        super.onDestroy()
    }
}
