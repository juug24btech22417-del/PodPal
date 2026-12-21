package com.podpal.data

import android.content.Context
import android.content.SharedPreferences
import com.podpal.core.PodModels
import com.podpal.core.PodState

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

    private fun deviceSp(): SharedPreferences {
        val prefix = deviceScopePrefix(dataDeviceAddress())
        if (prefix.isEmpty()) return sp
        if (DEVICE_KEYS.any { sp.contains(it) }) migrateLegacyKeys(sp, prefix, DEVICE_KEYS)
        return ScopedPrefs(sp, prefix)
    }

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

    fun saveLocation(latitude: Double, longitude: Double, time: Long) {
        sp.edit()
            .putLong(KEY_LOC_LAT, java.lang.Double.doubleToRawLongBits(latitude))
            .putLong(KEY_LOC_LON, java.lang.Double.doubleToRawLongBits(longitude))
            .putLong(KEY_LOC_TIME, time)
            .apply()
    }

    fun lastLatitude(): Double = java.lang.Double.longBitsToDouble(sp.getLong(KEY_LOC_LAT, 0L))
    fun lastLongitude(): Double = java.lang.Double.longBitsToDouble(sp.getLong(KEY_LOC_LON, 0L))
    fun lastLocationTime(): Long = sp.getLong(KEY_LOC_TIME, 0L)

    private companion object {
        val DEVICE_KEYS = setOf(
            KEY_NAME, KEY_LEFT, KEY_RIGHT, KEY_CASE,
            KEY_LEFT_CHG, KEY_RIGHT_CHG, KEY_CASE_CHG,
            KEY_WEARING, KEY_SEEN, KEY_COLOR,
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
        const val KEY_LOC_LAT = "loc_lat"
        const val KEY_LOC_LON = "loc_lon"
        const val KEY_LOC_TIME = "loc_time"
        const val KEY_SCAN_VARIANT = "scan_variant"
        const val KEY_COLOR = "last_color"
    }
}
