package com.podpal.ui

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateUtils
import android.view.View
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.podpal.R
import com.podpal.core.PodState
import com.podpal.data.Prefs
import com.podpal.data.SavedLocation
import com.podpal.databinding.ActivityFindBinding
import com.podpal.service.LoudSound
import com.podpal.service.LocationSaver
import com.podpal.service.PodMonitorService
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** "Find my AirPods": last known place, walking signal guide, per-bud status, plus a loud ring. */
class FindActivity : AppCompatActivity() {

    private lateinit var binding: ActivityFindBinding
    private lateinit var prefs: Prefs
    private val sound by lazy { LoudSound(this) }
    private val handler = Handler(Looper.getMainLooper())
    private val stopRinging = Runnable { stopSound() }

    private var smoothedRssi: Float? = null
    private var smoothedLeft: Float? = null
    private var smoothedRight: Float? = null
    private val signalHistory = ArrayDeque<Pair<Long, Float>>()
    private var lastMapKey: String? = null
    private var capturingLocation = false

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        renderLastLocation()
        maybeCaptureOnOpen()
    }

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
                renderLastLocation()
                return@setOnClickListener
            }
            openMaps(latitude, longitude)
        }

        binding.btnSaveLocation.setOnClickListener {
            Haptics.tap(it)
            if (!LocationSaver.canCapture(this)) {
                renderLastLocation()
                return@setOnClickListener
            }
            val address = prefs.dataDeviceAddress()
            binding.btnSaveLocation.isEnabled = false
            LocationSaver.capture(this, address, fresh = true) { saved ->
                binding.btnSaveLocation.isEnabled = true
                renderLastLocation()
                renderLocationHistory()
                Toast.makeText(
                    this,
                    if (saved != null) R.string.location_saved else R.string.location_save_failed,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }

        binding.btnEnableLocation.setOnClickListener {
            Haptics.tap(it)
            if (!LocationSaver.hasPermission(this)) {
                locationPermissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                    ),
                )
            } else {
                try {
                    startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                } catch (_: Exception) {
                    Toast.makeText(this, R.string.location_off, Toast.LENGTH_LONG).show()
                }
            }
        }

        binding.btnClearLocations.setOnClickListener {
            Haptics.tap(it)
            confirmClearLocations()
        }

        binding.switchFindLeftBehind.isChecked = prefs.leftBehindAlert
        binding.switchFindLeftBehind.setOnCheckedChangeListener { v, checked ->
            prefs.leftBehindAlert = checked
            Haptics.tick(v)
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
                launch {
                    PodMonitorService.budSignals.collect { renderBudSignals(it) }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        renderState(PodMonitorService.state.value)
        renderSignal(PodMonitorService.lastRssi.value)
        renderBudSignals(PodMonitorService.budSignals.value)
        renderLastLocation()
        renderLocationHistory()
        updateRingAvailability()
        binding.switchFindLeftBehind.isChecked = prefs.leftBehindAlert
        maybeCaptureOnOpen()
    }

    /** Saves the current place now if location was just turned on, or the old place is stale. */
    private fun maybeCaptureOnOpen() {
        if (capturingLocation) return
        if (!LocationSaver.canCapture(this)) return
        if (PodMonitorService.state.value == null) return
        val address = prefs.dataDeviceAddress()
        val last = prefs.lastLocationTime()
        if (last != 0L && System.currentTimeMillis() - last < LOCATION_FRESH_MS) return
        capturingLocation = true
        LocationSaver.capture(this, address, fresh = true) {
            capturingLocation = false
            renderLastLocation()
            renderLocationHistory()
        }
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
        updateBudStatus()
        updateRingAvailability()
    }

    private fun renderSignal(rssi: Int?) {
        if (rssi == null || rssi == 0) {
            val connected = PodMonitorService.state.value != null
            binding.tvSignalLabel.text = if (connected) "No proximity signal" else "No signal"
            binding.tvSignalDbm.text = "— dBm"
            binding.radar.signal = null
            binding.pbSignalStrength.setProgressCompat(0, true)
            smoothedRssi = null
            signalHistory.clear()
            updateTrendViews(0, hasSignal = false)
            updateBudStatus()
            return
        }

        val now = System.currentTimeMillis()
        val smooth = smoothedRssi?.let { it * 0.65f + rssi * 0.35f } ?: rssi.toFloat()
        smoothedRssi = smooth
        signalHistory.addLast(now to smooth)
        while (signalHistory.isNotEmpty() && now - signalHistory.first().first > TREND_WINDOW_MS) {
            signalHistory.removeFirst()
        }
        val earlier = signalHistory.firstOrNull { now - it.first >= TREND_MIN_AGE_MS }?.second
        val delta = earlier?.let { smooth - it }
        val trend = when {
            delta == null -> 0
            delta >= TREND_DB -> 1
            delta <= -TREND_DB -> -1
            else -> 0
        }
        updateTrendViews(trend, hasSignal = true)

        val shown = smooth.roundToInt()
        val strength = (((shown + 95).coerceIn(0, 60)) * 100) / 60
        val (label, colorRes) = when {
            shown >= -55 -> "Very Close" to R.color.apple_green
            shown >= -70 -> "Near" to R.color.apple_blue
            shown >= -83 -> "Medium" to R.color.apple_blue
            else -> "Far" to R.color.apple_orange
        }
        binding.radar.signal = strength
        binding.tvSignalLabel.text = label
        binding.tvSignalDbm.text = "$shown dBm"
        binding.pbSignalStrength.setIndicatorColor(ContextCompat.getColor(this, colorRes))
        binding.pbSignalStrength.setProgressCompat(strength, true)
        updateBudStatus()
    }

    private fun updateTrendViews(trend: Int, hasSignal: Boolean) {
        val primary = ContextCompat.getColor(this, R.color.text_primary)
        val secondary = ContextCompat.getColor(this, R.color.text_secondary)
        val green = ContextCompat.getColor(this, R.color.apple_green)
        val orange = ContextCompat.getColor(this, R.color.apple_orange)
        when {
            !hasSignal -> {
                binding.tvSignalTrend.text = "→ Waiting for signal"
                binding.tvSignalTrend.setTextColor(secondary)
                binding.tvWalkGuide.text = "No Bluetooth signal is arriving. Open the case lid or take a bud out near the phone to read the signal."
                binding.tvWalkGuide.setTextColor(secondary)
            }
            trend > 0 -> {
                binding.tvSignalTrend.text = "↑ Signal trend: rising"
                binding.tvSignalTrend.setTextColor(green)
                binding.tvWalkGuide.text = "Signal is getting stronger, keep moving."
                binding.tvWalkGuide.setTextColor(primary)
            }
            trend < 0 -> {
                binding.tvSignalTrend.text = "↓ Signal trend: falling"
                binding.tvSignalTrend.setTextColor(orange)
                binding.tvWalkGuide.text = "Signal is weaker, turn back."
                binding.tvWalkGuide.setTextColor(primary)
            }
            else -> {
                binding.tvSignalTrend.text = "→ Signal trend: steady"
                binding.tvSignalTrend.setTextColor(secondary)
                binding.tvWalkGuide.text = "Signal is steady, look around slowly."
                binding.tvWalkGuide.setTextColor(secondary)
            }
        }
    }

    private fun renderBudSignals(signals: PodMonitorService.BudSignals) {
        smoothedLeft = smoothSide(smoothedLeft, signals.left)
        smoothedRight = smoothSide(smoothedRight, signals.right)
        updateBudStatus()
    }

    private fun smoothSide(current: Float?, rssi: Int?): Float? {
        if (rssi == null) return null
        return current?.let { it * 0.65f + rssi * 0.35f } ?: rssi.toFloat()
    }

    private fun updateBudStatus() {
        val state = PodMonitorService.state.value
        binding.tvLeftBudStatus.text = budStatus(state, isLeft = true, signal = smoothedLeft?.roundToInt())
        binding.tvRightBudStatus.text = budStatus(state, isLeft = false, signal = smoothedRight?.roundToInt())
    }

    private fun budStatus(state: PodState?, isLeft: Boolean, signal: Int?): String {
        if (state == null) return "Not visible"
        val battery = if (isLeft) state.left else state.right
        val inCase = if (isLeft) state.leftInCase else state.rightInCase
        val inEar = if (isLeft) state.leftInEar else state.rightInEar
        val pct = battery.percent?.let { "$it%" }
        if (inCase) {
            return listOfNotNull("In case", "Charging".takeIf { battery.charging }, pct).joinToString(" · ")
        }
        val where = if (inEar) "In ear" else "Out of case"
        if (signal != null) {
            val distance = when {
                signal >= -55 -> "Very close"
                signal >= -70 -> "Near"
                signal >= -83 -> "Medium"
                else -> "Far"
            }
            return listOfNotNull(where, distance, pct).joinToString(" · ")
        }
        return listOfNotNull(where, pct, "No signal").joinToString(" · ")
    }

    private fun renderLastLocation() {
        val hasPermission = LocationSaver.hasPermission(this)
        val locationOn = hasPermission && LocationSaver.isLocationEnabled(this)
        binding.btnEnableLocation.visibility = if (locationOn) View.GONE else View.VISIBLE
        binding.btnSaveLocation.visibility = if (locationOn) View.VISIBLE else View.GONE
        binding.btnEnableLocation.setText(
            if (hasPermission) R.string.turn_on_location else R.string.allow_location,
        )
        val time = prefs.lastLocationTime()
        if (time == 0L) {
            binding.findStatus.setText(
                when {
                    !hasPermission -> R.string.location_permission_needed
                    !locationOn -> R.string.location_off
                    else -> R.string.no_location_yet
                },
            )
            binding.btnMaps.isEnabled = false
            binding.findMap.visibility = View.GONE
            lastMapKey = null
            return
        }
        val relative = DateUtils.getRelativeTimeSpanString(
            time,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS,
        )
        val latitude = prefs.lastLatitude()
        val longitude = prefs.lastLongitude()
        val place = prefs.lastLocationPlace()
        val coords = "%.4f, %.4f".format(Locale.US, latitude, longitude)
        binding.findStatus.text = if (place != null) {
            "Last seen $relative · $place ($coords)"
        } else {
            getString(R.string.last_seen_at, relative, coords)
        }
        binding.btnMaps.isEnabled = true
        showMap(latitude, longitude)
    }

    private fun showMap(latitude: Double, longitude: Double) {
        val key = "$latitude,$longitude"
        binding.findMap.visibility = View.VISIBLE
        if (lastMapKey == key) return
        lastMapKey = key
        val lat = String.format(Locale.US, "%.6f", latitude)
        val lon = String.format(Locale.US, "%.6f", longitude)
        val html = """
            <!DOCTYPE html><html><head>
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css"/>
            <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
            <style>
              html,body,#map{height:100%;margin:0;background:#E5E4E0}
              .leaflet-control-attribution{font-size:9px;background:rgba(255,255,255,.7)}
            </style>
            </head><body><div id="map"></div><script>
            var map=L.map('map',{zoomControl:false,attributionControl:true,dragging:false,touchZoom:false,doubleClickZoom:false,scrollWheelZoom:false,boxZoom:false,keyboard:false});
            L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png',{maxZoom:19,attribution:'© OpenStreetMap'}).addTo(map);
            map.setView([$lat, $lon], 16);
            L.circleMarker([$lat, $lon],{radius:8,color:'#ffffff',weight:3,fillColor:'#1E1E1D',fillOpacity:1}).addTo(map);
            </script></body></html>
        """.trimIndent()
        binding.findMap.settings.javaScriptEnabled = true
        binding.findMap.settings.domStorageEnabled = true
        binding.findMap.settings.loadWithOverviewMode = true
        binding.findMap.settings.useWideViewPort = true
        binding.findMap.webViewClient = WebViewClient()
        binding.findMap.setBackgroundColor(Color.TRANSPARENT)
        binding.findMap.loadDataWithBaseURL("https://unpkg.com/", html, "text/html", "utf-8", null)
    }

    private fun renderLocationHistory() {
        val container = binding.locationHistoryContainer
        container.removeAllViews()
        val density = resources.displayMetrics.density
        val locations = prefs.locations()
        if (locations.isEmpty()) {
            container.addView(
                TextView(this).apply {
                    text = "No saved places yet."
                    setTextColor(ContextCompat.getColor(this@FindActivity, R.color.text_secondary))
                    textSize = 13f
                },
            )
            return
        }
        val timeFormat = SimpleDateFormat("h:mm a", Locale.getDefault())
        val dateFormat = SimpleDateFormat("MMM d", Locale.getDefault())
        val dayStamp = SimpleDateFormat("yyyyMMdd", Locale.US)
        val today = dayStamp.format(Date())
        val primary = ContextCompat.getColor(this, R.color.text_primary)
        val divider = ContextCompat.getColor(this, R.color.divider)
        locations.take(MAX_HISTORY_ITEMS).forEachIndexed { index, location ->
            if (index > 0) {
                container.addView(
                    View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            1,
                        ).apply {
                            topMargin = (9 * density).toInt()
                            bottomMargin = (9 * density).toInt()
                        }
                        setBackgroundColor(divider)
                    },
                )
            }
            val date = Date(location.time)
            val day = if (dayStamp.format(date) == today) "Today" else dateFormat.format(date)
            val place = location.place
                ?: "%.4f, %.4f".format(Locale.US, location.latitude, location.longitude)
            val row = TextView(this).apply {
                text = "$day ${timeFormat.format(date)} · $place"
                setTextColor(primary)
                textSize = 13.5f
                setPadding(0, (4 * density).toInt(), 0, (4 * density).toInt())
                setOnClickListener {
                    Haptics.tap(it)
                    openMaps(location.latitude, location.longitude)
                }
            }
            container.addView(row)
        }
    }

    private fun confirmClearLocations() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Clear saved locations?")
            .setMessage("This deletes the last seen place and location history for every pair.")
            .setPositiveButton("Clear") { _, _ ->
                prefs.clearAllLocations()
                renderLastLocation()
                renderLocationHistory()
                Toast.makeText(this, "Saved locations cleared", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun openMaps(latitude: Double, longitude: Double) {
        val lat = String.format(Locale.US, "%.6f", latitude)
        val lon = String.format(Locale.US, "%.6f", longitude)
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lon?q=$lat,$lon(AirPods)"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: Exception) {
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://maps.google.com/?q=$lat,$lon"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    private fun updateRingAvailability() {
        if (sound.isPlaying) return
        val state = PodMonitorService.state.value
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
        handler.removeCallbacksAndMessages(null)
        binding.findMap.destroy()
        super.onDestroy()
    }

    private companion object {
        const val MAX_RING_MS = 60_000L
        const val TREND_WINDOW_MS = 6_000L
        const val TREND_MIN_AGE_MS = 2_000L
        const val TREND_DB = 2f
        const val MAX_HISTORY_ITEMS = 8
        const val LOCATION_FRESH_MS = 2 * 60 * 1000L
    }
}
