package com.podpal.ui

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import androidx.appcompat.app.AppCompatActivity
import com.podpal.R
import com.podpal.core.PodColors
import com.podpal.core.PodModels
import com.podpal.data.Prefs
import com.podpal.databinding.ActivitySoundTestBinding
import com.podpal.service.PodMonitorService
import kotlin.math.PI
import kotlin.math.sin

/**
 * Apple-style Pods Sound & Fit Tester with animated acoustic ripples:
 * 1) Stereo Channel Sweep (Left -> Right -> Both)
 * 2) Ear Tip Fit & Bass Seal Tone
 * 3) 165 Hz Speaker Mesh Clean / Water Eject Pulse
 */
class SoundTestActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySoundTestBinding
    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())
    private val iosSpring = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    @Volatile
    private var playing = false
    private var audioThread: Thread? = null
    private var activeTrack: AudioTrack? = null
    private var rippleAnim: AnimatorSet? = null

    private enum class Channel { LEFT, RIGHT, BOTH }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySoundTestBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = Prefs(this)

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
        stopAudio()
        playing = true
        binding.btnStopTest.isEnabled = true
        binding.tvTestState.text = "Testing Ear Tip Fit…"
        binding.tvTestSubtitle.text = "If bass sounds thin, adjust or try a larger ear tip"
        animateChannel(Channel.BOTH)

        audioThread = Thread {
            try {
                playSweep(durationMs = 4000, startHz = 95.0, endHz = 440.0, leftGain = 0.8f, rightGain = 0.8f)
            } finally {
                runOnUiThread {
                    if (playing) {
                        stopAudio()
                        binding.tvTestState.text = "Fit Test Complete"
                        binding.tvTestSubtitle.text = "Strong low-end means your seal is tight"
                    }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    private fun startMeshCleanPulse() {
        stopAudio()
        playing = true
        binding.btnStopTest.isEnabled = true
        binding.tvTestState.text = "Cleaning Speaker Mesh…"
        binding.tvTestSubtitle.text = "Hold buds grille-down while the 165 Hz pulse runs"
        animateChannel(Channel.BOTH)

        audioThread = Thread {
            try {
                repeat(4) {
                    if (!playing) return@Thread
                    playChime(durationMs = 700, freqs = doubleArrayOf(165.0, 330.0), leftGain = 0.95f, rightGain = 0.95f)
                    Thread.sleep(180)
                }
            } catch (_: InterruptedException) {
            } finally {
                runOnUiThread {
                    if (playing) {
                        stopAudio()
                        binding.tvTestState.text = "Mesh Clean Complete"
                        binding.tvTestSubtitle.text = "Speaker grilles pulsed cleanly"
                    }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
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
        binding.btnStopTest.isEnabled = false
        binding.tvTestState.text = "Ready to Test"
        binding.tvTestSubtitle.text = "Put your AirPods in ear and tap a test below"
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
