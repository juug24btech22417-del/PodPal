package com.podpal.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.podpal.R
import com.podpal.core.PodModels
import com.podpal.core.PodState
import com.podpal.core.SmartBatteryEstimator
import com.podpal.data.Prefs
import com.podpal.ui.MainActivity

/** Builds the ongoing status notification and the case-open / low-battery alerts. */
class Notifier(private val context: Context) {

    private val manager: NotificationManager?
        get() = context.getSystemService(NotificationManager::class.java)

    fun monitor(state: PodState?): Notification {
        val prefs = Prefs(context)
        val title = prefs.displayName(state?.modelName)
        val text = state?.let { summary(it, prefs) } ?: "Waiting for AirPods…"
        val expanded = state?.let { expandedDetails(it, prefs) } ?: text

        return NotificationCompat.Builder(context, CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_pod)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp())
            .build()
    }

    fun updateMonitor(state: PodState) {
        manager?.notify(ID_MONITOR, monitor(state))
    }

    /** Used when the app may not draw over other apps, so the popup falls back to a heads-up alert. */
    fun showCasePopup(state: PodState) {
        if (!canNotify()) return
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_pod)
            .setContentTitle(state.modelName)
            .setContentText(summary(state))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(openApp())
            .build()
        manager?.notify(ID_POPUP, notification)
    }

    fun showLowBattery(state: PodState) {
        if (!canNotify()) return
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_pod)
            .setContentTitle(context.getString(R.string.low_battery_title))
            .setContentText(summary(state))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openApp())
            .build()
        manager?.notify(ID_LOW, notification)
    }

    fun showCaseFull() {
        notifyAlert(
            ID_CASE_FULL,
            context.getString(R.string.case_full_title),
            context.getString(R.string.case_full_text),
        )
    }

    fun showCaseLow(percent: Int) {
        notifyAlert(
            ID_CASE_LOW,
            context.getString(R.string.case_low_title),
            context.getString(R.string.case_low_text, percent),
        )
    }

    private fun notifyAlert(id: Int, title: String, text: String) {
        if (!canNotify()) return
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_pod)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openApp())
            .build()
        manager?.notify(id, notification)
    }

    private fun canNotify(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context,
        1,
        Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val CHANNEL_MONITOR = "monitor"
        const val CHANNEL_ALERTS = "alerts"
        const val ID_MONITOR = 1001
        const val ID_POPUP = 1002
        const val ID_LOW = 1003
        const val ID_CASE_FULL = 1004
        const val ID_CASE_LOW = 1005

        fun ensureChannels(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return

            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_MONITOR,
                    context.getString(R.string.channel_monitor),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = context.getString(R.string.channel_monitor_desc)
                    setShowBadge(false)
                },
            )

            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ALERTS,
                    context.getString(R.string.channel_alerts),
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = context.getString(R.string.channel_alerts_desc)
                    enableVibration(true)
                },
            )
        }

        fun summary(state: PodState, prefs: Prefs? = null): String {
            val parts = mutableListOf<String>()
            state.left.percent?.let { parts += "L $it%" }
            state.right.percent?.let { parts += "R $it%" }
            val casePct = state.caseBattery.percent ?: prefs?.lastCase()?.takeIf { it >= 0 }
            casePct?.let { parts += contextCase(it) }
            if (state.wearingAny) parts += "in ear"
            return if (parts.isEmpty()) "Connected" else parts.joinToString("  ·  ")
        }

        private fun expandedDetails(state: PodState, prefs: Prefs): String {
            val model = PodModels.byId(state.modelId)
                ?: PodModels.inferFromName(state.modelName)
            val useEstimate = prefs.smartBattery

            fun formatLine(
                label: String,
                percent: Int?,
                charging: Boolean,
                estimate: String?,
            ): String {
                val pctStr = when {
                    percent != null -> "$percent%"
                    charging -> "Charging"
                    else -> "—"
                }
                val suffix = when {
                    charging && percent != null -> " · Charging"
                    !charging && estimate != null -> " · $estimate"
                    else -> ""
                }
                return "$label: $pctStr$suffix"
            }

            if (model?.isSingleHeadset == true) {
                val pct = state.left.percent ?: state.right.percent
                val chg = state.left.charging || state.right.charging
                val est = if (useEstimate && !chg && pct != null) {
                    PodMonitorService.leftEstimate(pct)
                        ?: SmartBatteryEstimator.baselineEstimate(pct, isCase = false)
                } else null
                return formatLine("Headphones", pct, chg, est)
            }

            val leftEst = if (useEstimate && !state.left.charging && state.left.percent != null) {
                PodMonitorService.leftEstimate(state.left.percent)
                    ?: SmartBatteryEstimator.baselineEstimate(state.left.percent, isCase = false)
            } else null
            val rightEst = if (useEstimate && !state.right.charging && state.right.percent != null) {
                PodMonitorService.rightEstimate(state.right.percent)
                    ?: SmartBatteryEstimator.baselineEstimate(state.right.percent, isCase = false)
            } else null
            val casePct = state.caseBattery.percent ?: prefs.lastCase().takeIf { it >= 0 }
            val caseChg = if (state.caseBattery.percent != null || state.caseBattery.charging) {
                state.caseBattery.charging
            } else {
                prefs.lastCaseCharging()
            }
            val caseEst = if (useEstimate && !caseChg && casePct != null) {
                PodMonitorService.caseEstimate(casePct)
                    ?: SmartBatteryEstimator.baselineEstimate(casePct, isCase = true)
            } else null

            return listOf(
                formatLine("Left", state.left.percent, state.left.charging, leftEst),
                formatLine("Right", state.right.percent, state.right.charging, rightEst),
                formatLine("Case", casePct, caseChg, caseEst),
            ).joinToString("\n")
        }

        private fun contextCase(percent: Int): String = "Case $percent%"
    }
}
