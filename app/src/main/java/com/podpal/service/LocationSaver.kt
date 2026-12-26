package com.podpal.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.podpal.data.Prefs
import com.podpal.data.SavedLocation
import java.util.Locale

/**
 * Remembers roughly where one pair was last seen. Android has no way to ask
 * the earbuds for their own position, so this is "last place my phone saw them".
 */
object LocationSaver {

    private const val FRESH_TIMEOUT_MS = 5_000L

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /** True when the phone's location switch is on. */
    fun isLocationEnabled(context: Context): Boolean {
        val manager = context.applicationContext.getSystemService(LocationManager::class.java)
            ?: return false
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                manager.isLocationEnabled
            } else {
                manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }
        } catch (_: Exception) {
            false
        }
    }

    fun canCapture(context: Context): Boolean = hasPermission(context) && isLocationEnabled(context)

    /**
     * Saves the phone's current position for [address], or the active pair when
     * [address] is null. [fresh] asks Android for a new fix and falls back to the
     * last known place. [onSaved] runs on the main thread.
     */
    // Lint cannot follow the hasPermission() helper, so the guard is invisible
    // to it. Permission is checked above and every location call is wrapped in
    // try/catch, so the access is safe.
    @SuppressLint("MissingPermission")
    fun capture(
        context: Context,
        address: String? = null,
        fresh: Boolean = false,
        onSaved: ((SavedLocation?) -> Unit)? = null,
    ) {
        if (!hasPermission(context) || !isLocationEnabled(context)) {
            onSaved?.invoke(null)
            return
        }
        val appContext = context.applicationContext
        val manager = appContext.getSystemService(LocationManager::class.java)
        if (manager == null) {
            onSaved?.invoke(null)
            return
        }
        val prefs = Prefs(appContext)
        val target = address ?: prefs.dataDeviceAddress()
        val main = Handler(Looper.getMainLooper())

        fun finish(location: Location?) {
            if (location == null) {
                main.post { onSaved?.invoke(null) }
                return
            }
            val capturedAt = System.currentTimeMillis()
            Thread {
                val place = resolvePlace(appContext, location.latitude, location.longitude)
                val saved = SavedLocation(
                    time = capturedAt,
                    latitude = location.latitude,
                    longitude = location.longitude,
                    place = place,
                )
                prefs.saveLocationFor(target, saved.latitude, saved.longitude, capturedAt, place)
                main.post { onSaved?.invoke(saved) }
            }.start()
        }

        if (!fresh) {
            finish(lastKnown(manager))
            return
        }

        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter {
                try {
                    manager.isProviderEnabled(it)
                } catch (_: Exception) {
                    false
                }
            }
        if (providers.isEmpty()) {
            finish(lastKnown(manager))
            return
        }

        val signal = CancellationSignal()
        val listeners = ArrayList<android.location.LocationListener>()
        var done = false
        fun stop() {
            signal.cancel()
            listeners.forEach {
                try {
                    manager.removeUpdates(it)
                } catch (_: Exception) {
                }
            }
            listeners.clear()
        }
        val timeout = Runnable {
            if (!done) {
                done = true
                stop()
                finish(lastKnown(manager))
            }
        }
        main.postDelayed(timeout, FRESH_TIMEOUT_MS)

        if (Build.VERSION.SDK_INT >= 30) {
            for (provider in providers) {
                try {
                    manager.getCurrentLocation(
                        provider,
                        signal,
                        ContextCompat.getMainExecutor(appContext),
                    ) { location ->
                        if (location != null && !done) {
                            done = true
                            main.removeCallbacks(timeout)
                            stop()
                            finish(location)
                        }
                    }
                } catch (_: Exception) {
                }
            }
        } else {
            // Android 10 has no getCurrentLocation(); ask for one fresh fix instead.
            for (provider in providers) {
                try {
                    val listener = object : android.location.LocationListener {
                        override fun onLocationChanged(location: Location) {
                            if (!done) {
                                done = true
                                main.removeCallbacks(timeout)
                                stop()
                                finish(location)
                            }
                        }
                        override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
                        override fun onProviderEnabled(provider: String) {}
                        override fun onProviderDisabled(provider: String) {}
                    }
                    listeners += listener
                    requestSingleUpdate(manager, provider, listener)
                } catch (_: Exception) {
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun requestSingleUpdate(
        manager: LocationManager,
        provider: String,
        listener: android.location.LocationListener,
    ) {
        manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
    }

    /** Newest cached position across the phone's location providers. */
    private fun lastKnown(manager: LocationManager): Location? {
        var best: Location? = null
        for (provider in listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
        )) {
            val location = try {
                manager.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            } ?: continue
            if (best == null || location.time > best.time) best = location
        }
        return best
    }

    @Suppress("DEPRECATION")
    private fun resolvePlace(context: Context, latitude: Double, longitude: Double): String? = try {
        if (!Geocoder.isPresent()) {
            null
        } else {
            val place = Geocoder(context, Locale.getDefault())
                .getFromLocation(latitude, longitude, 1)
                ?.firstOrNull()
            placeName(place)
        }
    } catch (_: Exception) {
        null
    }

    private fun placeName(place: Address?): String? {
        if (place == null) return null
        val street = place.thoroughfare?.takeIf { it.isNotBlank() }
        val area = place.subLocality?.takeIf { it.isNotBlank() }
        val city = place.locality?.takeIf { it.isNotBlank() }
        val parts = listOfNotNull(street, area, city).distinct()
        return parts.joinToString(", ").takeIf { it.isNotBlank() }
            ?: place.adminArea?.takeIf { it.isNotBlank() }
    }
}
