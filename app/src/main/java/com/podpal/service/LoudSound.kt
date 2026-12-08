package com.podpal.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.sin

/**
 * Plays a loud alternating beep through whatever audio route is active, which
 * for AirPods means straight into your ears. The clip is generated into the
 * cache directory so the app ships without audio assets.
 */
class LoudSound(private val context: Context) {

    private var player: MediaPlayer? = null
    private var previousVolume = -1

    val isPlaying: Boolean get() = player != null

    fun start(): Boolean {
        stop()
        val audio = context.getSystemService(AudioManager::class.java) ?: return false
        val btDevice = findBluetoothOutput(audio) ?: return false

        previousVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, max, 0)

        val file = ToneWave.ensure(context)
        player = try {
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                setDataSource(file.absolutePath)
                isLooping = true
                prepare()
                // Force output strictly to the Bluetooth headset so it never plays on the phone speaker.
                setPreferredDevice(btDevice)
                start()
            }
        } catch (e: Exception) {
            null
        }
        if (player == null) {
            restoreVolume()
            return false
        }
        return true
    }

    companion object {
        fun isBluetoothAudioConnected(context: Context): Boolean {
            val audio = context.getSystemService(AudioManager::class.java) ?: return false
            return findBluetoothOutput(audio) != null
        }

        private fun findBluetoothOutput(audio: AudioManager): AudioDeviceInfo? {
            val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            return outputs.firstOrNull { dev ->
                dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
            }
        }
    }

    fun stop() {
        val current = player ?: return
        player = null
        try {
            current.stop()
        } catch (ignored: IllegalStateException) {
        }
        try {
            current.release()
        } catch (ignored: Exception) {
        }
        restoreVolume()
    }

    private fun restoreVolume() {
        if (previousVolume < 0) return
        context.getSystemService(AudioManager::class.java)
            ?.setStreamVolume(AudioManager.STREAM_MUSIC, previousVolume, 0)
        previousVolume = -1
    }
}

/** Writes a short two-tone WAV once, then reuses it. */
object ToneWave {

    private const val SAMPLE_RATE = 44100
    private const val SECONDS = 4
    private const val FADE_MS = 40L
    private const val BEEP_MS = 260L
    private const val GAP_MS = 120L

    fun ensure(context: Context): File {
        val file = File(context.cacheDir, "podpal_ring.wav")
        if (!file.exists() || file.length() == 0L) write(file)
        return file
    }

    private fun write(file: File) {
        val total = SAMPLE_RATE * SECONDS
        val samples = ShortArray(total)
        val cycle = BEEP_MS + GAP_MS + BEEP_MS + GAP_MS

        for (i in 0 until total) {
            val ms = i * 1000L / SAMPLE_RATE
            val phase = ms % cycle
            val inFirst = phase < BEEP_MS
            val inSecond = phase in (BEEP_MS + GAP_MS) until (BEEP_MS + GAP_MS + BEEP_MS)
            if (!inFirst && !inSecond) continue

            val offset = if (inFirst) phase else phase - (BEEP_MS + GAP_MS)
            val frequency = if (inFirst) 1046.5 else 1568.0
            val envelope = when {
                offset < FADE_MS -> offset.toDouble() / FADE_MS
                offset > BEEP_MS - FADE_MS -> (BEEP_MS - offset).toDouble() / FADE_MS
                else -> 1.0
            }
            val value = sin(2.0 * PI * frequency * i / SAMPLE_RATE) * 0.9 * envelope
            samples[i] = (value * Short.MAX_VALUE).toInt().toShort()
        }

        val dataSize = total * 2
        DataOutputStream(BufferedOutputStream(FileOutputStream(file))).use { out ->
            out.writeBytes("RIFF")
            out.writeIntLe(36 + dataSize)
            out.writeBytes("WAVE")
            out.writeBytes("fmt ")
            out.writeIntLe(16)
            out.writeShortLe(1)              // PCM
            out.writeShortLe(1)              // mono
            out.writeIntLe(SAMPLE_RATE)
            out.writeIntLe(SAMPLE_RATE * 2)  // byte rate
            out.writeShortLe(2)              // block align
            out.writeShortLe(16)             // bits per sample
            out.writeBytes("data")
            out.writeIntLe(dataSize)
            for (sample in samples) out.writeShortLe(sample.toInt())
        }
    }

    private fun DataOutputStream.writeIntLe(value: Int) {
        write(value and 0xFF)
        write((value shr 8) and 0xFF)
        write((value shr 16) and 0xFF)
        write((value shr 24) and 0xFF)
    }

    private fun DataOutputStream.writeShortLe(value: Int) {
        write(value and 0xFF)
        write((value shr 8) and 0xFF)
    }
}
