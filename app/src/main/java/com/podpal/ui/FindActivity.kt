package com.podpal.ui

import android.content.Intent
import android.location.Geocoder
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.podpal.R
import com.podpal.core.PodState
import com.podpal.data.Prefs
import com.podpal.databinding.ActivityFindBinding
import com.podpal.service.LoudSound
import com.podpal.service.LocationSaver
import com.podpal.service.PodMonitorService
import kotlinx.coroutines.launch
import java.util.Locale

/** "Find my AirPods": last known place they were seen, plus a loud ring. */
class FindActivity : AppCompatActivity() {

    private lateinit var binding: ActivityFindBinding
    private lateinit var prefs: Prefs
    private val sound by lazy { LoudSound(this) }
    private val handler = Handler(Looper.getMainLooper())
    private val stopRinging = Runnable { stopSound() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityFindBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.sections.revealSections()
        prefs = Prefs(this)

        binding.toolbar.setNavigationOnClickListener {
            Haptics.tick(it)
            finish()
        }

        binding.btnRing.setOnClickListener {
            if (!sound.start()) {
                updateRingAvailability()
                return@setOnClickListener
            }
            Haptics.confirm(this)
            binding.btnRing.setEnabled(false)
            binding.btnStop.setEnabled(true)
            binding.ringStatus.setText(R.string.ringing)
            handler.postDelayed(stopRinging, MAX_RING_MS)
        }

        binding.btnStop.setOnClickListener {
            Haptics.tap(it)
            stopSound()
        }

        binding.btnMaps.setOnClickListener {
            Haptics.tap(it)
            val latitude = prefs.lastLatitude()
            val longitude = prefs.lastLongitude()
            if (latitude == 0.0 && longitude == 0.0) {
                binding.findStatus.setText(R.string.no_location_yet)
                return@setOnClickListener
            }
            try {
                startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("geo:$latitude,$longitude?q=$latitude,$longitude(AirPods)"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            } catch (_: Exception) {
                startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://maps.google.com/?q=$latitude,$longitude"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }

        if (!LocationSaver.hasPermission(this)) {
            binding.findStatus.setText(R.string.location_permission_needed)
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    PodMonitorService.state.collect { renderState(it) }
                }
                launch {
                    PodMonitorService.lastRssi.collect { renderSignal(it) }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        renderState(PodMonitorService.state.value)
        renderSignal(PodMonitorService.lastRssi.value)
        renderLastLocation()
        updateRingAvailability()
    }

    private fun renderState(state: PodState?) {
        binding.visibilityStatus.setText(
            when {
                state == null -> R.string.buds_not_visible
                state.wearingAny -> R.string.buds_in_ear
                state.lidOpen == true -> R.string.buds_case_open
                else -> R.string.buds_connected
            },
        )
        if (state != null && state.rssi != 0) {
            renderSignal(state.rssi)
        }
        updateRingAvailability()
    }

    private fun renderSignal(rssi: Int?) {
        if (rssi == null || rssi == 0) {
            val connected = PodMonitorService.state.value != null
            binding.tvSignalLabel.text = if (connected) "Connected (waiting for BLE RSSI)" else "Waiting for BLE signal…"
            binding.tvSignalDbm.text = "— dBm"
            binding.radar.signal = null
            binding.pbSignalStrength.setProgressCompat(0, true)
            return
        }
        val strength = (((rssi + 95).coerceIn(0, 60)) * 100) / 60
        val (label, colorRes) = when {
            rssi >= -55 -> "Very Close" to R.color.apple_green
            rssi >= -70 -> "Near" to R.color.apple_blue
            rssi >= -83 -> "Medium" to R.color.apple_blue
            else -> "Far" to R.color.apple_orange
        }
        binding.radar.signal = strength
        binding.tvSignalLabel.text = label
        binding.tvSignalDbm.text = "$rssi dBm"
        binding.pbSignalStrength.setIndicatorColor(ContextCompat.getColor(this, colorRes))
        binding.pbSignalStrength.setProgressCompat(strength, true)
    }

    private fun renderLastLocation() {
        val time = prefs.lastLocationTime()
        if (time == 0L) {
            binding.findStatus.setText(R.string.no_location_yet)
            binding.btnMaps.isEnabled = false
            return
        }
        val relative = DateUtils.getRelativeTimeSpanString(
            time,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS,
        )
        val latitude = prefs.lastLatitude()
        val longitude = prefs.lastLongitude()
        val coords = "%.4f, %.4f".format(latitude, longitude)
        binding.findStatus.text = getString(R.string.last_seen_at, relative, coords)
        binding.btnMaps.isEnabled = true

        Thread {
            try {
                @Suppress("DEPRECATION")
                val place = Geocoder(this, Locale.getDefault())
                    .getFromLocation(latitude, longitude, 1)
                    ?.firstOrNull()
                val address = listOfNotNull(place?.thoroughfare, place?.subLocality, place?.locality)
                    .distinct()
                    .joinToString(", ")
                if (address.isNotBlank()) {
                    handler.post {
                        if (!isDestroyed) {
                            binding.findStatus.text = "Last seen $relative · $address ($coords)"
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }.start()
    }

    private fun updateRingAvailability() {
        if (sound.isPlaying) return
        val state = com.podpal.service.PodMonitorService.state.value
        val model = com.podpal.core.PodModels.byId(state?.modelId ?: prefs.modelId)
        val btAudioReady = LoudSound.isBluetoothAudioConnected(this)
        val bothInClosedCase = state != null && state.leftInCase && state.rightInCase && state.lidOpen == false

        if (btAudioReady && !bothInClosedCase) {
            binding.btnRing.isEnabled = true
            binding.ringStatus.text = "Ready — rings through your earbuds over Bluetooth"
        } else {
            binding.btnRing.isEnabled = false
            val name = model?.name ?: "Your AirPods"
            binding.ringStatus.text = when {
                model?.hasCaseSpeaker == true ->
                    "$name case speaker requires Apple's Find My network. Take a bud out of the case to ring it."
                model?.isSingleHeadset == true ->
                    "Connect $name over Bluetooth to ring the headphones."
                else ->
                    "$name case has no speaker. Ringing only works when at least one bud is out of the case and connected."
            }
        }
    }

    private fun stopSound() {
        handler.removeCallbacks(stopRinging)
        sound.stop()
        binding.btnRing.setEnabled(true)
        binding.btnStop.setEnabled(false)
        binding.ringStatus.setText(R.string.ring_stopped)
    }

    override fun onDestroy() {
        stopSound()
        super.onDestroy()
    }

    private companion object {
        const val MAX_RING_MS = 60_000L
    }
}
