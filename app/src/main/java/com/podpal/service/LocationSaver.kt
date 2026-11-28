package com.podpal.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import com.podpal.data.Prefs

/**
 * Remembers roughly where the AirPods were last seen. Android has no way to ask
 * the earbuds for their own position, so this is "last place my phone saw them".
 */
object LocationSaver {

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun capture(context: Context) {
        if (!hasPermission(context)) return
        val manager = context.getSystemService(LocationManager::class.java) ?: return

        var best: Location? = null
        for (provider in listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
        )) {
            val location = try {
                manager.getLastKnownLocation(provider)
            } catch (e: SecurityException) {
                null
            } catch (e: IllegalArgumentException) {
                null
            } ?: continue

            if (best == null || location.time > best.time) best = location
        }

        best?.let {
            Prefs(context).saveLocation(it.latitude, it.longitude, System.currentTimeMillis())
        }
    }
}
