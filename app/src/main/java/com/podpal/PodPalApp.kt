package com.podpal

import android.app.Application
import android.content.res.Configuration
import android.os.Build
import com.podpal.data.Prefs
import com.podpal.ui.Appearance
import com.podpal.ui.widget.PodWidgetProvider

class PodPalApp : Application() {

    override fun onCreate() {
        super.onCreate()
        Appearance.apply(this, Prefs(this))
    }

    /** Widgets follow the system too when the appearance is set to System. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        PodWidgetProvider.refreshAll(this)
        // Pre-Android 12 has no platform app night mode, so re-resolve System here.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            val prefs = Prefs(this)
            if (prefs.themeMode == Appearance.SYSTEM) Appearance.apply(this, prefs)
        }
    }
}
