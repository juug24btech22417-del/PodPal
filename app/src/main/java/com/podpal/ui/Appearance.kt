package com.podpal.ui

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import com.podpal.data.Prefs

/** App-wide appearance: follow the system, or force light / dark. */
object Appearance {

    const val SYSTEM = 0
    const val LIGHT = 1
    const val DARK = 2

    /**
     * Applies the saved choice.
     *
     * Android 12+ has a per-app night mode in the platform, which both survives process death
     * and updates running activities correctly when switching back to System. Older versions
     * fall back to AppCompat's local override.
     */
    fun apply(context: Context, prefs: Prefs) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val uiModeManager = context.getSystemService(UiModeManager::class.java) ?: return
            uiModeManager.setApplicationNightMode(
                when (prefs.themeMode) {
                    LIGHT -> UiModeManager.MODE_NIGHT_NO
                    DARK -> UiModeManager.MODE_NIGHT_YES
                    else -> UiModeManager.MODE_NIGHT_AUTO
                },
            )
        } else {
            // AppCompat can read a stale configuration after a forced mode, so resolve the
            // system choice ourselves instead of relying on MODE_NIGHT_FOLLOW_SYSTEM.
            AppCompatDelegate.setDefaultNightMode(
                when (prefs.themeMode) {
                    LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
                    DARK -> AppCompatDelegate.MODE_NIGHT_YES
                    else -> if (isSystemDark()) {
                        AppCompatDelegate.MODE_NIGHT_YES
                    } else {
                        AppCompatDelegate.MODE_NIGHT_NO
                    }
                },
            )
        }
    }

    /** Whether the phone itself is in dark mode, regardless of the in-app choice. */
    fun isSystemDark(): Boolean =
        (Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
}
