package com.podpal.data

import android.content.SharedPreferences

/** Prefix for the stored data of one bonded AirPods pair. */
internal fun deviceScopePrefix(address: String?): String =
    if (address.isNullOrBlank()) "" else "dev_${address.trim().uppercase()}_"

/**
 * Moves pre-device data into the first device's scope, so an upgrade keeps the
 * history that was already recorded. Keys are removed once moved, so this is
 * safe to call again.
 */
internal fun migrateLegacyKeys(base: SharedPreferences, prefix: String, keys: Collection<String>) {
    if (prefix.isEmpty()) return
    val all = base.all
    val editor = base.edit()
    for (key in keys) {
        val value = all[key] ?: continue
        val target = prefix + key
        if (!base.contains(target)) {
            when (value) {
                is String -> editor.putString(target, value)
                is Int -> editor.putInt(target, value)
                is Long -> editor.putLong(target, value)
                is Float -> editor.putFloat(target, value)
                is Boolean -> editor.putBoolean(target, value)
                is Set<*> -> editor.putStringSet(target, value.filterIsInstance<String>().toSet())
            }
        }
        editor.remove(key)
    }
    editor.apply()
}

/** Removes every key stored under one device's prefix. */
internal fun clearScopedKeys(base: SharedPreferences, prefix: String) {
    if (prefix.isEmpty()) return
    val editor = base.edit()
    base.all.keys.filter { it.startsWith(prefix) }.forEach { editor.remove(it) }
    editor.apply()
}

/** SharedPreferences view whose keys all live under one device's prefix. */
internal class ScopedPrefs(
    private val base: SharedPreferences,
    private val prefix: String,
) : SharedPreferences {

    private fun k(key: String) = prefix + key

    override fun getAll(): MutableMap<String, *> =
        base.all.filterKeys { it.startsWith(prefix) }
            .mapKeys { it.key.removePrefix(prefix) }
            .toMutableMap()

    override fun getString(key: String, defValue: String?): String? =
        base.getString(k(key), defValue)

    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? {
        val value = base.getStringSet(k(key), null) ?: return defValues
        return HashSet(value)
    }

    override fun getInt(key: String, defValue: Int): Int = base.getInt(k(key), defValue)

    override fun getLong(key: String, defValue: Long): Long = base.getLong(k(key), defValue)

    override fun getFloat(key: String, defValue: Float): Float = base.getFloat(k(key), defValue)

    override fun getBoolean(key: String, defValue: Boolean): Boolean =
        base.getBoolean(k(key), defValue)

    override fun contains(key: String): Boolean = base.contains(k(key))

    override fun edit(): SharedPreferences.Editor = ScopedEditor(base, base.edit(), prefix)

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) {
    }

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) {
    }
}

internal class ScopedEditor(
    private val owner: SharedPreferences,
    private val base: SharedPreferences.Editor,
    private val prefix: String,
) : SharedPreferences.Editor {

    private fun k(key: String) = prefix + key

    override fun putString(key: String, value: String?): SharedPreferences.Editor =
        apply { base.putString(k(key), value) }

    override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor =
        apply { base.putStringSet(k(key), values?.let { HashSet(it) }) }

    override fun putInt(key: String, value: Int): SharedPreferences.Editor =
        apply { base.putInt(k(key), value) }

    override fun putLong(key: String, value: Long): SharedPreferences.Editor =
        apply { base.putLong(k(key), value) }

    override fun putFloat(key: String, value: Float): SharedPreferences.Editor =
        apply { base.putFloat(k(key), value) }

    override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor =
        apply { base.putBoolean(k(key), value) }

    override fun remove(key: String): SharedPreferences.Editor =
        apply { base.remove(k(key)) }

    override fun clear(): SharedPreferences.Editor = apply {
        val scopedKeys = owner.all.keys.filter { it.startsWith(prefix) }
        scopedKeys.forEach { base.remove(it) }
    }

    override fun commit(): Boolean = base.commit()

    override fun apply() {
        base.apply()
    }
}
