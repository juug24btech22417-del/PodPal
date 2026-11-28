package com.podpal.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.podpal.data.Prefs

/** Restarts monitoring after a reboot so notifications keep working. */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!Prefs(context).monitoring) return
        try {
            PodMonitorService.start(context)
        } catch (e: Exception) {
            // Android may refuse a foreground service start from boot on some ROMs.
        }
    }
}
