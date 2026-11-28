package com.podpal.ui.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.podpal.R
import com.podpal.core.AncMode
import com.podpal.data.Prefs
import com.podpal.service.PodMonitorService
import com.podpal.ui.MainActivity

/**
 * Large (4x2) iOS-style home screen widget with real AirPods Pro renders,
 * battery bars, and a 1-tap ANC toggle pill.
 */
class PodWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_CYCLE_ANC) {
            val current = PodMonitorService.state.value?.ancMode ?: AncMode.OFF
            val next = when (current) {
                AncMode.NOISE_CANCELLATION -> AncMode.TRANSPARENCY
                AncMode.TRANSPARENCY, AncMode.ADAPTIVE -> AncMode.OFF
                AncMode.OFF -> AncMode.NOISE_CANCELLATION
            }
            PodMonitorService.setAncMode(next)
            refreshAll(context)
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) update(context, manager, id)
    }

    companion object {
        const val ACTION_CYCLE_ANC = "com.podpal.widget.CYCLE_ANC"

        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            for (id in manager.getAppWidgetIds(ComponentName(context, PodWidgetProvider::class.java))) {
                update(context, manager, id)
            }
            PodSmallWidgetProvider.refreshAll(context)
            PodMediumWidgetProvider.refreshAll(context)
        }

        internal fun formatValue(percent: Int, charging: Boolean): String = when {
            percent < 0 && charging -> "⚡"
            percent < 0 -> "—"
            charging -> "$percent% ⚡"
            else -> "$percent%"
        }

        internal fun openAppPendingIntent(context: Context, requestCode: Int): PendingIntent =
            PendingIntent.getActivity(
                context,
                requestCode,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        private fun update(context: Context, manager: AppWidgetManager, id: Int) {
            val prefs = Prefs(context)
            val live = PodMonitorService.state.value
            val views = RemoteViews(context.packageName, R.layout.widget_pod)

            views.setTextViewText(R.id.widgetTitle, live?.modelName ?: prefs.lastName())

            val ancLabel = when (live?.ancMode) {
                AncMode.NOISE_CANCELLATION -> "ANC: On"
                AncMode.TRANSPARENCY, AncMode.ADAPTIVE -> "Transparency"
                AncMode.OFF, null -> "ANC: Off"
            }
            views.setTextViewText(R.id.widgetAncPill, ancLabel)

            val ancIntent = PendingIntent.getBroadcast(
                context,
                201,
                Intent(context, PodWidgetProvider::class.java).setAction(ACTION_CYCLE_ANC),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            views.setOnClickPendingIntent(R.id.widgetAncPill, ancIntent)

            val left = live?.left?.percent ?: prefs.lastLeft()
            val leftChg = live?.left?.charging ?: prefs.lastLeftCharging()
            val right = live?.right?.percent ?: prefs.lastRight()
            val rightChg = live?.right?.charging ?: prefs.lastRightCharging()
            val case = live?.caseBattery?.percent ?: prefs.lastCase()
            val caseChg = live?.caseBattery?.charging ?: prefs.lastCaseCharging()

            views.setTextViewText(R.id.widgetLeftValue, formatValue(left, leftChg))
            views.setProgressBar(R.id.widgetLeftBar, 100, left.coerceAtLeast(0), false)

            views.setTextViewText(R.id.widgetRightValue, formatValue(right, rightChg))
            views.setProgressBar(R.id.widgetRightBar, 100, right.coerceAtLeast(0), false)

            views.setTextViewText(R.id.widgetCaseValue, formatValue(case, caseChg))
            views.setProgressBar(R.id.widgetCaseBar, 100, case.coerceAtLeast(0), false)

            views.setOnClickPendingIntent(R.id.widgetRoot, openAppPendingIntent(context, 200))
            manager.updateAppWidget(id, views)
        }
    }
}

/** Compact Small (2x1) widget showing Left & Right AirPods battery. */
class PodSmallWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) update(context, manager, id)
    }

    companion object {
        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            for (id in manager.getAppWidgetIds(ComponentName(context, PodSmallWidgetProvider::class.java))) {
                update(context, manager, id)
            }
        }

        private fun update(context: Context, manager: AppWidgetManager, id: Int) {
            val prefs = Prefs(context)
            val live = PodMonitorService.state.value
            val views = RemoteViews(context.packageName, R.layout.widget_pod_small)

            val left = live?.left?.percent ?: prefs.lastLeft()
            val leftChg = live?.left?.charging ?: prefs.lastLeftCharging()
            val right = live?.right?.percent ?: prefs.lastRight()
            val rightChg = live?.right?.charging ?: prefs.lastRightCharging()

            views.setTextViewText(R.id.widgetLeftValue, PodWidgetProvider.formatValue(left, leftChg))
            views.setTextViewText(R.id.widgetRightValue, PodWidgetProvider.formatValue(right, rightChg))
            views.setOnClickPendingIntent(R.id.widgetRoot, PodWidgetProvider.openAppPendingIntent(context, 202))
            manager.updateAppWidget(id, views)
        }
    }
}

/** Medium (4x1) horizontal bar widget showing Left, Right & Case battery. */
class PodMediumWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) update(context, manager, id)
    }

    companion object {
        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            for (id in manager.getAppWidgetIds(ComponentName(context, PodMediumWidgetProvider::class.java))) {
                update(context, manager, id)
            }
        }

        private fun update(context: Context, manager: AppWidgetManager, id: Int) {
            val prefs = Prefs(context)
            val live = PodMonitorService.state.value
            val views = RemoteViews(context.packageName, R.layout.widget_pod_medium)

            val left = live?.left?.percent ?: prefs.lastLeft()
            val leftChg = live?.left?.charging ?: prefs.lastLeftCharging()
            val right = live?.right?.percent ?: prefs.lastRight()
            val rightChg = live?.right?.charging ?: prefs.lastRightCharging()
            val case = live?.caseBattery?.percent ?: prefs.lastCase()
            val caseChg = live?.caseBattery?.charging ?: prefs.lastCaseCharging()

            views.setTextViewText(R.id.widgetLeftValue, PodWidgetProvider.formatValue(left, leftChg))
            views.setTextViewText(R.id.widgetRightValue, PodWidgetProvider.formatValue(right, rightChg))
            views.setTextViewText(R.id.widgetCaseValue, PodWidgetProvider.formatValue(case, caseChg))
            views.setOnClickPendingIntent(R.id.widgetRoot, PodWidgetProvider.openAppPendingIntent(context, 203))
            manager.updateAppWidget(id, views)
        }
    }
}
