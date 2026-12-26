package com.podpal.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.podpal.R
import com.podpal.core.PodModels
import com.podpal.core.PodState
import com.podpal.core.SmartBatteryEstimator
import com.podpal.data.Prefs
import com.podpal.data.SavedLocation
import com.podpal.ui.FindActivity
import com.podpal.ui.MainActivity

/** Builds the ongoing status notification and the case-open / low-battery alerts. */
class Notifier(private val context: Context) {

    private val manager: NotificationManager?
        get() = context.getSystemService(NotificationManager::class.java)

    fun monitor(state: PodState?): Notification {
        val prefs = Prefs(context)
        val title = prefs.displayName(state?.modelName)
        val text = state?.let { summary(it, prefs) } ?: context.getString(R.string.status_waiting)

        val collapsed = RemoteViews(context.packageName, R.layout.notif_monitor_collapsed).apply {
            setTextViewText(R.id.notifCollapsedTitle, title)
            setTextViewText(R.id.notifCollapsedSummary, text)
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_pod)
            .setContentTitle(title)
            .setContentText(text)
            .setCustomContentView(collapsed)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp())

        if (state != null) {
            builder.setCustomBigContentView(buildExpandedRemoteViews(state, title, prefs))
        }
        return builder.build()
    }

    private fun buildExpandedRemoteViews(
        state: PodState,
        title: String,
        prefs: Prefs,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.notif_monitor_expanded)
        val model = PodModels.byId(state.modelId) ?: PodModels.inferFromName(state.modelName)
        val isSingle = model?.isSingleHeadset == true
        val useEstimate = prefs.smartBattery

        val statusLabel = when {
            isSingle -> context.getString(R.string.status_connected)
            state.lidOpen == true -> context.getString(R.string.status_case_open)
            state.wearingBoth -> context.getString(R.string.status_in_ear_both)
            state.wearingAny -> context.getString(R.string.status_in_ear)
            else -> context.getString(R.string.status_connected)
        }
        views.setTextViewText(R.id.notifExpandedTitle, title)
        views.setTextViewText(R.id.notifExpandedStatus, statusLabel)

        fun compactEst(raw: String?): String? =
            raw?.removePrefix("~")?.removeSuffix(" left")?.trim()?.takeIf { it.isNotEmpty() }

        fun bindRow(
            blueBarId: Int,
            greenBarId: Int,
            textId: Int,
            badgeId: Int,
            percent: Int?,
            charging: Boolean,
            inEar: Boolean,
            estimate: String?,
        ) {
            val progress = percent ?: if (charging) 100 else 0
            views.setViewVisibility(blueBarId, if (charging) View.GONE else View.VISIBLE)
            views.setViewVisibility(greenBarId, if (charging) View.VISIBLE else View.GONE)
            views.setProgressBar(if (charging) greenBarId else blueBarId, 100, progress, false)

            val label = when {
                percent != null && !charging && estimate != null -> "$percent% · $estimate"
                percent != null -> "$percent%"
                charging -> context.getString(R.string.charging)
                else -> context.getString(R.string.unknown_battery)
            }
            views.setTextViewText(textId, label)

            when {
                charging -> {
                    views.setImageViewResource(badgeId, R.drawable.ic_bolt)
                    views.setViewVisibility(badgeId, View.VISIBLE)
                }
                inEar -> {
                    views.setImageViewResource(badgeId, R.drawable.ic_ear)
                    views.setViewVisibility(badgeId, View.VISIBLE)
                }
                else -> {
                    views.setViewVisibility(badgeId, View.INVISIBLE)
                }
            }
        }

        if (isSingle) {
            val pct = state.left.percent ?: state.right.percent
            val chg = state.left.charging || state.right.charging
            val est = if (useEstimate && !chg && pct != null) {
                compactEst(
                    PodMonitorService.leftEstimate(pct)
                        ?: SmartBatteryEstimator.baselineEstimate(pct, isCase = false),
                )
            } else null
            views.setImageViewResource(R.id.notifIconLeft, model?.singleIcon ?: R.drawable.pod_max)
            bindRow(
                R.id.notifBarLeftBlue, R.id.notifBarLeftGreen,
                R.id.notifTextLeft, R.id.notifBadgeLeft,
                pct, chg, state.wearingAny, est,
            )
            views.setViewVisibility(R.id.notifRowRight, View.GONE)
            views.setViewVisibility(R.id.notifRowCase, View.GONE)
            return views
        }

        views.setImageViewResource(R.id.notifIconLeft, model?.leftIcon ?: R.drawable.pod_pro_left)
        views.setImageViewResource(R.id.notifIconRight, model?.rightIcon ?: R.drawable.pod_pro_right)
        views.setImageViewResource(R.id.notifIconCase, model?.caseIcon ?: R.drawable.pod_pro_case)
        views.setViewVisibility(R.id.notifRowRight, View.VISIBLE)
        views.setViewVisibility(R.id.notifRowCase, View.VISIBLE)

        val leftEst = if (useEstimate && !state.left.charging && state.left.percent != null) {
            compactEst(
                PodMonitorService.leftEstimate(state.left.percent)
                    ?: SmartBatteryEstimator.baselineEstimate(state.left.percent, isCase = false),
            )
        } else null
        bindRow(
            R.id.notifBarLeftBlue, R.id.notifBarLeftGreen,
            R.id.notifTextLeft, R.id.notifBadgeLeft,
            state.left.percent, state.left.charging, state.leftInEar, leftEst,
        )

        val rightEst = if (useEstimate && !state.right.charging && state.right.percent != null) {
            compactEst(
                PodMonitorService.rightEstimate(state.right.percent)
                    ?: SmartBatteryEstimator.baselineEstimate(state.right.percent, isCase = false),
            )
        } else null
        bindRow(
            R.id.notifBarRightBlue, R.id.notifBarRightGreen,
            R.id.notifTextRight, R.id.notifBadgeRight,
            state.right.percent, state.right.charging, state.rightInEar, rightEst,
        )

        val casePct = state.caseBattery.percent ?: prefs.lastCase().takeIf { it >= 0 }
        val caseChg = if (state.caseBattery.percent != null || state.caseBattery.charging) {
            state.caseBattery.charging
        } else {
            prefs.lastCaseCharging()
        }
        val caseEst = if (useEstimate && !caseChg && casePct != null) {
            compactEst(
                PodMonitorService.caseEstimate(casePct)
                    ?: SmartBatteryEstimator.baselineEstimate(casePct, isCase = true),
            )
        } else null
        bindRow(
            R.id.notifBarCaseBlue, R.id.notifBarCaseGreen,
            R.id.notifTextCase, R.id.notifBadgeCase,
            casePct, caseChg, false, caseEst,
        )

        return views
    }

    fun updateMonitor(state: PodState) {
        manager?.notify(ID_MONITOR, monitor(state))
    }

    /** Used when the app may not draw over other apps, so the popup falls back to a heads-up alert. */
    fun showCasePopup(state: PodState) {
        if (!canNotify()) return
        val prefs = Prefs(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_pod)
            .setContentTitle(prefs.displayName(state.modelName))
            .setContentText(summary(state, prefs))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(openApp())
            .build()
        manager?.notify(ID_POPUP, notification)
    }

    fun showLowBattery(state: PodState, detail: String? = null, notificationId: Int = ID_LOW) {
        if (!canNotify()) return
        val body = detail ?: summary(state, Prefs(context))
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_pod)
            .setContentTitle(context.getString(R.string.low_battery_title))
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(openApp())
            .build()
        manager?.notify(notificationId, notification)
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

    /** Left-behind alert: the pods dropped while out of the case, with the last saved place. */
    fun showDisconnectLocation(location: SavedLocation, deviceName: String) {
        if (!canNotify()) return
        val where = location.place ?: "%.4f, %.4f".format(location.latitude, location.longitude)
        val text = "$deviceName disconnected away from the case. Last saved place: $where. Tap to open Find."
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_pod)
            .setContentTitle("Left-behind alert")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(openFind())
            .build()
        manager?.notify(ID_DISCONNECT_LOCATION, notification)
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

    private fun openFind(): PendingIntent = PendingIntent.getActivity(
        context,
        2,
        Intent(context, FindActivity::class.java)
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
        const val ID_LOW_RIGHT = 1006
        const val ID_LOW_CASE = 1007
        const val ID_DISCONNECT_LOCATION = 1008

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
            val model = PodModels.byId(state.modelId) ?: PodModels.inferFromName(state.modelName)
            if (model?.isSingleHeadset == true) {
                val pct = state.left.percent ?: state.right.percent
                val chg = state.left.charging || state.right.charging
                return when {
                    pct != null && chg -> "$pct% · Charging"
                    pct != null -> "$pct%"
                    chg -> "Charging"
                    else -> "Connected"
                }
            }
            val parts = mutableListOf<String>()
            state.left.percent?.let { parts += "L $it%" }
            state.right.percent?.let { parts += "R $it%" }
            val casePct = state.caseBattery.percent ?: prefs?.lastCase()?.takeIf { it >= 0 }
            casePct?.let { parts += contextCase(it) }
            if (state.wearingAny) parts += "in ear"
            return if (parts.isEmpty()) "Connected" else parts.joinToString("  ·  ")
        }

        private fun contextCase(percent: Int): String = "Case $percent%"
    }
}
