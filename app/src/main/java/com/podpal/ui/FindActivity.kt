package com.podpal.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import androidx.appcompat.app.AppCompatActivity
import com.podpal.R
import com.podpal.data.Prefs
import com.podpal.databinding.ActivityFindBinding
import com.podpal.service.LoudSound
import com.podpal.service.LocationSaver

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
        prefs = Prefs(this)

        binding.toolbar.setNavigationOnClickListener {
            Haptics.tick(it)
            finish()
        }

        binding.btnRing.setOnClickListener {
            Haptics.confirm(this)
            sound.start()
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
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:$latitude,$longitude?q=$latitude,$longitude"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }

        if (!LocationSaver.hasPermission(this)) {
            binding.findStatus.setText(R.string.location_permission_needed)
        }
    }

    override fun onResume() {
        super.onResume()
        val state = com.podpal.service.PodMonitorService.state.value

        binding.visibilityStatus.setText(
            when {
                state == null -> R.string.buds_not_visible
                state.wearingAny -> R.string.buds_in_ear
                state.lidOpen == true -> R.string.buds_case_open
                else -> R.string.buds_connected
            },
        )

        val time = prefs.lastLocationTime()
        binding.findStatus.setText(
            when {
                time == 0L -> getString(R.string.no_location_yet)
                else -> {
                    val relative = DateUtils.getRelativeTimeSpanString(
                        time,
                        System.currentTimeMillis(),
                        DateUtils.MINUTE_IN_MILLIS,
                    )
                    val latitude = prefs.lastLatitude()
                    val longitude = prefs.lastLongitude()
                    getString(R.string.last_seen_at, relative, "%.4f, %.4f".format(latitude, longitude))
                }
            },
        )
        binding.btnMaps.setEnabled(prefs.lastLocationTime() != 0L)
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
