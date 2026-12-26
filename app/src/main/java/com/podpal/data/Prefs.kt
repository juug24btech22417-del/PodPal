package com.podpal.data

import android.content.Context
import android.content.SharedPreferences
import com.podpal.core.PodModels
import com.podpal.core.PodState
import org.json.JSONArray
import org.json.JSONObject

/** A saved "last seen" place for one pair. */
data class SavedLocation(
    val time: Long,
    val latitude: Double,
    val longitude: Double,
    val place: String? = null,
)

/** Small SharedPreferences wrapper: settings plus the last known readings. */
class Prefs(context: Context) {

    private val appContext = context.applicationContext

    private val sp = appContext
        .getSharedPreferences("podpal", Context.MODE_PRIVATE)

    var monitoring: Boolean
        get() = sp.getBoolean(KEY_MONITORING, false)
        set(value) = sp.edit().putBoolean(KEY_MONITORING, value).apply()

    var modelId: Int
        get() = sp.getInt(KEY_MODEL, PodModels.AIRPODS_PRO_1)
        set(value) = sp.edit().putInt(KEY_MODEL, value).apply()

    /** 0 = follow system, 1 = always light, 2 = always dark. */
    var themeMode: Int
        get() = sp.getInt(KEY_THEME_MODE, 0)
        set(value) = sp.edit().putInt(KEY_THEME_MODE, value).apply()

    /** ISO week key of the last weekly Pod Wrapped popup, so it shows once per week. */
    var wrappedPopupShownWeek: String?
        get() = sp.getString(KEY_WRAPPED_SHOWN_WEEK, null)?.takeIf { it.isNotBlank() }
        set(value) {
            if (value.isNullOrBlank()) sp.edit().remove(KEY_WRAPPED_SHOWN_WEEK).apply()
            else sp.edit().putString(KEY_WRAPPED_SHOWN_WEEK, value).apply()
        }

    /** 0 = minimal, 1 = transitions only, 2 = cinematic. */
    var motion: Int
        get() = sp.getInt("motion", 2)
        set(value) = sp.edit().putInt("motion", value).apply()

    var autoPause: Boolean
        get() = sp.getBoolean(KEY_AUTO_PAUSE, true)
        set(value) = sp.edit().putBoolean(KEY_AUTO_PAUSE, value).apply()

    var smartAutoAnc: Boolean
        get() = sp.getBoolean(KEY_SMART_AUTO_ANC, false)
        set(value) = sp.edit().putBoolean(KEY_SMART_AUTO_ANC, value).apply()

    var autoAncOneBudOut: Boolean
        get() = sp.getBoolean(KEY_AUTO_ANC_ONE_BUD, true)
        set(value) = sp.edit().putBoolean(KEY_AUTO_ANC_ONE_BUD, value).apply()

    var autoAncOnCall: Boolean
        get() = sp.getBoolean(KEY_AUTO_ANC_CALL, true)
        set(value) = sp.edit().putBoolean(KEY_AUTO_ANC_CALL, value).apply()

    var autoAncLowBatteryOff: Boolean
        get() = sp.getBoolean(KEY_AUTO_ANC_LOW_BAT, true)
        set(value) = sp.edit().putBoolean(KEY_AUTO_ANC_LOW_BAT, value).apply()

    /** Show a predicted time-to-empty alongside the raw percentage. */
    var smartBattery: Boolean
        get() = sp.getBoolean(KEY_SMART_BATTERY, true)
        set(value) = sp.edit().putBoolean(KEY_SMART_BATTERY, value).apply()

    /** Wake Google Assistant / Gemini when pressing the AirPods stem. */
    var stemAssistant: Boolean
        get() = sp.getBoolean(KEY_STEM_ASSISTANT, true)
        set(value) = sp.edit().putBoolean(KEY_STEM_ASSISTANT, value).apply()

    /** Wire press type: 0x07 = Triple Press (default), 0x08 = Long Press. */
    var stemTriggerType: Int
        get() = sp.getInt(KEY_STEM_TRIGGER, 0x07)
        set(value) = sp.edit().putInt(KEY_STEM_TRIGGER, value).apply()

    var casePopup: Boolean
        get() = sp.getBoolean(KEY_POPUP, true)
        set(value) = sp.edit().putBoolean(KEY_POPUP, value).apply()

    var lowBatteryAlert: Boolean
        get() = sp.getBoolean(KEY_LOW_BATTERY, true)
        set(value) = sp.edit().putBoolean(KEY_LOW_BATTERY, value).apply()

    /** Alert when the pods disconnect while they are out of the case. */
    var leftBehindAlert: Boolean
        get() = sp.getBoolean(KEY_LEFT_BEHIND, true)
        set(value) = sp.edit().putBoolean(KEY_LEFT_BEHIND, value).apply()

    var lowBatteryThreshold: Int
        get() = sp.getInt(KEY_LOW_BATTERY_THRESHOLD, 20).coerceIn(10, 30)
        set(value) = sp.edit().putInt(KEY_LOW_BATTERY_THRESHOLD, value.coerceIn(10, 30)).apply()

    var caseFullAlert: Boolean
        get() = sp.getBoolean(KEY_CASE_FULL, true)
        set(value) = sp.edit().putBoolean(KEY_CASE_FULL, value).apply()

    var speakOnInsert: Boolean
        get() = sp.getBoolean(KEY_SPEAK_INSERT, true)
        set(value) = sp.edit().putBoolean(KEY_SPEAK_INSERT, value).apply()

    var speakLowBattery: Boolean
        get() = sp.getBoolean(KEY_SPEAK_LOW, true)
        set(value) = sp.edit().putBoolean(KEY_SPEAK_LOW, value).apply()

    fun saveState(state: PodState) {
        val editor = deviceSp().edit()
            .putString(KEY_NAME, state.modelName)
            .putBoolean(KEY_WEARING, state.wearingAny)
            .putLong(KEY_SEEN, state.updatedAt)

        if (state.left.percent != null || state.left.charging) {
            editor.putInt(KEY_LEFT, state.left.percent ?: -1)
            editor.putBoolean(KEY_LEFT_CHG, state.left.charging)
        }
        if (state.right.percent != null || state.right.charging) {
            editor.putInt(KEY_RIGHT, state.right.percent ?: -1)
            editor.putBoolean(KEY_RIGHT_CHG, state.right.charging)
        }
        if (state.caseBattery.percent != null || state.caseBattery.charging) {
            editor.putInt(KEY_CASE, state.caseBattery.percent ?: -1)
            editor.putBoolean(KEY_CASE_CHG, state.caseBattery.charging)
        }
        if (state.colorCode >= 0) {
            editor.putInt(KEY_COLOR, state.colorCode)
        }
        editor.apply()
    }

    var lastScanVariant: Int
        get() = sp.getInt(KEY_SCAN_VARIANT, 0)
        set(value) = sp.edit().putInt(KEY_SCAN_VARIANT, value).apply()

    /** Tactile haptic feedback across buttons, switches and ANC controls. */
    var hapticsEnabled: Boolean
        get() = sp.getBoolean(KEY_HAPTICS, true)
        set(value) = sp.edit().putBoolean(KEY_HAPTICS, value).apply()

    /** Optional user-defined name; null/blank falls back to the AirPods' own name. */
    var customName: String?
        get() = sp.getString(KEY_CUSTOM_NAME, null)?.takeIf { it.isNotBlank() }
        set(value) {
            val trimmed = value?.trim()?.takeIf { it.isNotEmpty() }
            if (trimmed == null) sp.edit().remove(KEY_CUSTOM_NAME).apply()
            else sp.edit().putString(KEY_CUSTOM_NAME, trimmed).apply()
        }

    var activeDeviceAddress: String?
        get() = sp.getString(KEY_ACTIVE_DEVICE, null)?.takeIf { it.isNotBlank() }
        set(value) {
            if (value.isNullOrBlank()) sp.edit().remove(KEY_ACTIVE_DEVICE).apply()
            else sp.edit().putString(KEY_ACTIVE_DEVICE, value).apply()
        }

    /** Last bonded pair the service saw connected, used in Auto mode. */
    var lastConnectedAddress: String?
        get() = sp.getString(KEY_LAST_CONNECTED, null)?.takeIf { it.isNotBlank() }
        set(value) {
            if (value.isNullOrBlank()) sp.edit().remove(KEY_LAST_CONNECTED).apply()
            else sp.edit().putString(KEY_LAST_CONNECTED, value).apply()
        }

    /** The pair whose data (battery, history, insights) is shown right now. */
    fun dataDeviceAddress(): String? = activeDeviceAddress ?: lastConnectedAddress

    /** Removes every saved reading, graph, insight and name for one bonded pair. */
    fun forgetDevice(address: String) {
        val addr = address.trim().uppercase()
        val prefix = deviceScopePrefix(addr)
        val nameKey = "$KEY_PROFILE_NAME_PREFIX$addr"
        val editor = sp.edit()
        sp.all.keys.forEach { key ->
            if (key.startsWith(prefix) || key.equals(nameKey, ignoreCase = true)) {
                editor.remove(key)
            }
        }
        if (activeDeviceAddress?.equals(addr, ignoreCase = true) == true) editor.remove(KEY_ACTIVE_DEVICE)
        if (lastConnectedAddress?.equals(addr, ignoreCase = true) == true) editor.remove(KEY_LAST_CONNECTED)
        editor.apply()

        val usage = appContext.getSharedPreferences("podpal_usage", Context.MODE_PRIVATE)
        clearScopedKeys(usage, prefix)
    }

    private fun deviceSpFor(address: String?): SharedPreferences {
        val prefix = deviceScopePrefix(address)
        if (prefix.isEmpty()) return sp
        if (DEVICE_KEYS.any { sp.contains(it) }) migrateLegacyKeys(sp, prefix, DEVICE_KEYS)
        return ScopedPrefs(sp, prefix)
    }

    private fun deviceSp(): SharedPreferences = deviceSpFor(dataDeviceAddress())

    fun customNameFor(address: String?): String? {
        if (address.isNullOrBlank()) return null
        return sp.getString("${KEY_PROFILE_NAME_PREFIX}$address", null)?.takeIf { it.isNotBlank() }
    }

    fun setCustomNameFor(address: String, name: String?) {
        val trimmed = name?.trim()?.takeIf { it.isNotEmpty() }
        val key = "${KEY_PROFILE_NAME_PREFIX}$address"
        if (trimmed == null) sp.edit().remove(key).apply()
        else sp.edit().putString(key, trimmed).apply()
    }

    fun displayName(fallback: String? = null): String =
        customNameFor(dataDeviceAddress())
            ?: customName
            ?: fallback?.takeIf { it.isNotBlank() }
            ?: lastName()

    fun lastName(): String = deviceSp().getString(KEY_NAME, null) ?: PodModels.nameOf(modelId)
    fun lastLeft(): Int = deviceSp().getInt(KEY_LEFT, -1)
    fun lastRight(): Int = deviceSp().getInt(KEY_RIGHT, -1)
    fun lastCase(): Int = deviceSp().getInt(KEY_CASE, -1)
    fun lastLeftCharging(): Boolean = deviceSp().getBoolean(KEY_LEFT_CHG, false)
    fun lastRightCharging(): Boolean = deviceSp().getBoolean(KEY_RIGHT_CHG, false)
    fun lastCaseCharging(): Boolean = deviceSp().getBoolean(KEY_CASE_CHG, false)
    fun lastColor(): Int = deviceSp().getInt(KEY_COLOR, -1)
    fun lastSeen(): Long = deviceSp().getLong(KEY_SEEN, 0L)

    fun saveLocation(latitude: Double, longitude: Double, time: Long, place: String? = null) {
        saveLocationFor(dataDeviceAddress(), latitude, longitude, time, place)
    }

    /** Saves one place under [address]'s scope and adds it to that pair's short history. */
    fun saveLocationFor(address: String?, latitude: Double, longitude: Double, time: Long, place: String?) {
        val scoped = deviceSpFor(address)
        val history = readLocations(scoped).toMutableList()
        val fresh = SavedLocation(time, latitude, longitude, place)
        val last = history.lastOrNull()
        val sameSpot = last != null &&
            time - last.time < LOCATION_MERGE_MS &&
            distanceMeters(last, fresh) < LOCATION_MERGE_METERS
        if (sameSpot && last != null) {
            history[history.lastIndex] = SavedLocation(
                time = time,
                latitude = latitude,
                longitude = longitude,
                place = place?.takeIf { it.isNotBlank() } ?: last.place,
            )
        } else {
            history += fresh
        }
        val trimmed = history.takeLast(MAX_LOCATIONS)
        val editor = scoped.edit()
            .putLong(KEY_LOC_LAT, java.lang.Double.doubleToRawLongBits(latitude))
            .putLong(KEY_LOC_LON, java.lang.Double.doubleToRawLongBits(longitude))
            .putLong(KEY_LOC_TIME, time)
            .putString(KEY_LOC_HISTORY, encodeLocations(trimmed))
        if (place.isNullOrBlank()) editor.remove(KEY_LOC_PLACE) else editor.putString(KEY_LOC_PLACE, place)
        editor.apply()
    }

    fun lastLatitude(): Double = java.lang.Double.longBitsToDouble(deviceSp().getLong(KEY_LOC_LAT, 0L))
    fun lastLongitude(): Double = java.lang.Double.longBitsToDouble(deviceSp().getLong(KEY_LOC_LON, 0L))
    fun lastLocationTime(): Long = deviceSp().getLong(KEY_LOC_TIME, 0L)
    fun lastLocationPlace(): String? = deviceSp().getString(KEY_LOC_PLACE, null)?.takeIf { it.isNotBlank() }

    /** Recent places for the pair shown now, newest first. */
    fun locations(): List<SavedLocation> = locationsFor(dataDeviceAddress())

    /** Recent places for [address], newest first. */
    fun locationsFor(address: String?): List<SavedLocation> =
        readLocations(deviceSpFor(address)).asReversed()

    /** Most recent place for [address], or null when none was saved. */
    fun locationFor(address: String?): SavedLocation? = locationsFor(address).firstOrNull()

    private fun readLocations(scoped: SharedPreferences): List<SavedLocation> {
        val raw = scoped.getString(KEY_LOC_HISTORY, null)
        if (!raw.isNullOrBlank()) {
            try {
                val array = JSONArray(raw)
                val list = ArrayList<SavedLocation>(array.length())
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val time = obj.optLong("t", 0L)
                    if (time <= 0L) continue
                    list += SavedLocation(
                        time = time,
                        latitude = obj.optDouble("lat", 0.0),
                        longitude = obj.optDouble("lon", 0.0),
                        place = if (obj.isNull("place")) null else obj.optString("place").takeIf { it.isNotBlank() },
                    )
                }
                if (list.isNotEmpty()) return list
            } catch (_: Exception) {
            }
        }
        val time = scoped.getLong(KEY_LOC_TIME, 0L)
        if (time <= 0L) return emptyList()
        return listOf(
            SavedLocation(
                time = time,
                latitude = java.lang.Double.longBitsToDouble(scoped.getLong(KEY_LOC_LAT, 0L)),
                longitude = java.lang.Double.longBitsToDouble(scoped.getLong(KEY_LOC_LON, 0L)),
                place = scoped.getString(KEY_LOC_PLACE, null)?.takeIf { it.isNotBlank() },
            ),
        )
    }

    private fun encodeLocations(locations: List<SavedLocation>): String {
        val array = JSONArray()
        for (loc in locations) {
            array.put(
                JSONObject()
                    .put("t", loc.time)
                    .put("lat", loc.latitude)
                    .put("lon", loc.longitude)
                    .put("place", loc.place ?: JSONObject.NULL),
            )
        }
        return array.toString()
    }

    /** Deletes the last seen place and location history for every pair. */
    fun clearAllLocations() {
        val locationKeys = setOf(KEY_LOC_LAT, KEY_LOC_LON, KEY_LOC_TIME, KEY_LOC_PLACE, KEY_LOC_HISTORY)
        val editor = sp.edit()
        sp.all.keys.forEach { key ->
            if (locationKeys.any { key == it || key.endsWith("_$it") }) editor.remove(key)
        }
        editor.apply()
    }

    companion object {
        const val MAX_LOCATIONS = 10
        private const val LOCATION_MERGE_MS = 10 * 60 * 1000L
        private const val LOCATION_MERGE_METERS = 100.0

        /** Great-circle distance between two saved places, in metres. */
        fun distanceMeters(a: SavedLocation, b: SavedLocation): Double {
            val r = 6_371_000.0
            val dLat = Math.toRadians(b.latitude - a.latitude)
            val dLon = Math.toRadians(b.longitude - a.longitude)
            val s = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
                Math.cos(Math.toRadians(a.latitude)) * Math.cos(Math.toRadians(b.latitude)) *
                Math.sin(dLon / 2) * Math.sin(dLon / 2)
            return 2 * r * Math.asin(kotlin.math.sqrt(s.coerceIn(0.0, 1.0)))
        }

        private val DEVICE_KEYS = setOf(
            KEY_NAME, KEY_LEFT, KEY_RIGHT, KEY_CASE,
            KEY_LEFT_CHG, KEY_RIGHT_CHG, KEY_CASE_CHG,
            KEY_WEARING, KEY_SEEN, KEY_COLOR,
            KEY_LOC_LAT, KEY_LOC_LON, KEY_LOC_TIME,
        )
        const val KEY_LAST_CONNECTED = "last_connected_address"
        const val KEY_MONITORING = "monitoring"
        const val KEY_MODEL = "model_id"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_AUTO_PAUSE = "auto_pause"
        const val KEY_SMART_AUTO_ANC = "smart_auto_anc"
        const val KEY_AUTO_ANC_ONE_BUD = "auto_anc_one_bud"
        const val KEY_AUTO_ANC_CALL = "auto_anc_call"
        const val KEY_AUTO_ANC_LOW_BAT = "auto_anc_low_bat"
        const val KEY_SMART_BATTERY = "smart_battery"
        const val KEY_STEM_ASSISTANT = "stem_assistant"
        const val KEY_STEM_TRIGGER = "stem_trigger"
        const val KEY_HAPTICS = "haptics_enabled"
        const val KEY_POPUP = "case_popup"
        const val KEY_LOW_BATTERY = "low_battery"
        const val KEY_LOW_BATTERY_THRESHOLD = "low_battery_threshold"
        const val KEY_LEFT_BEHIND = "left_behind_alert"
        const val KEY_ACTIVE_DEVICE = "active_device_address"
        const val KEY_PROFILE_NAME_PREFIX = "profile_name_"
        const val KEY_CASE_FULL = "case_full"
        const val KEY_SPEAK_INSERT = "speak_insert"
        const val KEY_SPEAK_LOW = "speak_low"
        const val KEY_NAME = "last_name"
        const val KEY_CUSTOM_NAME = "custom_name"
        const val KEY_LEFT = "last_left"
        const val KEY_RIGHT = "last_right"
        const val KEY_CASE = "last_case"
        const val KEY_LEFT_CHG = "last_left_chg"
        const val KEY_RIGHT_CHG = "last_right_chg"
        const val KEY_CASE_CHG = "last_case_chg"
        const val KEY_WEARING = "last_wearing"
        const val KEY_SEEN = "last_seen"
        private const val KEY_LOC_LAT = "loc_lat"
        private const val KEY_LOC_LON = "loc_lon"
        private const val KEY_LOC_TIME = "loc_time"
        private const val KEY_LOC_PLACE = "loc_place"
        private const val KEY_LOC_HISTORY = "loc_history"
        const val KEY_SCAN_VARIANT = "scan_variant_v3"
        const val KEY_WRAPPED_SHOWN_WEEK = "wrapped_shown_week"
        const val KEY_COLOR = "last_color"
    }
}
