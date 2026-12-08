package com.podpal.ui.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.podpal.R
import com.podpal.core.AncMode
import com.podpal.core.PodModels
import com.podpal.data.Prefs
import com.podpal.service.PodMonitorService
import com.podpal.ui.Appearance
import com.podpal.ui.MainActivity

/**
 * Large (4x2) iOS-style home screen widget with real AirPods Pro renders,
 * battery bars, and a 1-tap ANC toggle pill.
 */
class PodWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_CYCLE_ANC -> {
                val current = PodMonitorService.state.value?.ancMode ?: AncMode.OFF
                val next = when (current) {
                    AncMode.NOISE_CANCELLATION -> AncMode.TRANSPARENCY
                    AncMode.TRANSPARENCY, AncMode.ADAPTIVE -> AncMode.OFF
                    AncMode.OFF -> AncMode.NOISE_CANCELLATION
                }
                PodMonitorService.setAncMode(next)
                refreshAll(context)
            }
            ACTION_QUICK_SWITCH -> {
                PodMonitorService.quickSwitchToPhone(context)
            }
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) update(context, manager, id)
    }

    companion object {
        const val ACTION_CYCLE_ANC = "com.podpal.widget.CYCLE_ANC"
        const val ACTION_QUICK_SWITCH = "com.podpal.widget.QUICK_SWITCH"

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

        /**
         * The launcher inflates widget layouts itself, so their @color references follow the
         * phone's system theme. When the user forced Light or Dark in the app, recolour the
         * theme-dependent pieces explicitly so the widget matches the app.
         */
        internal fun styleForAppearance(
            views: RemoteViews,
            context: Context,
            prefs: Prefs,
            primary: IntArray,
            secondary: IntArray,
            pill: Int = 0,
            backgroundLight: Int = R.drawable.bg_widget_light,
            backgroundDark: Int = R.drawable.bg_widget_dark,
        ) {
            // Always set the theme-dependent colours explicitly: the launcher inflates widget
            // layouts with its own configuration, so @color references can disagree with the app.
            val dark = when (prefs.themeMode) {
                Appearance.LIGHT -> false
                Appearance.DARK -> true
                else -> Appearance.isSystemDark()
            }
            views.setInt(
                R.id.widgetRoot,
                "setBackgroundResource",
                if (dark) backgroundDark else backgroundLight,
            )
            val primaryColor = ContextCompat.getColor(
                context,
                if (dark) R.color.widget_text_primary_dark else R.color.widget_text_primary_light,
            )
            val secondaryColor = ContextCompat.getColor(
                context,
                if (dark) R.color.widget_text_secondary_dark else R.color.widget_text_secondary_light,
            )
            primary.forEach { views.setTextColor(it, primaryColor) }
            secondary.forEach { views.setTextColor(it, secondaryColor) }
            if (pill != 0) {
                views.setInt(
                    pill,
                    "setBackgroundResource",
                    if (dark) R.drawable.bg_widget_pill_dark else R.drawable.bg_widget_pill_light,
                )
            }
        }

        private fun update(context: Context, manager: AppWidgetManager, id: Int) {
            val prefs = Prefs(context)
            val live = PodMonitorService.state.value
            val views = RemoteViews(context.packageName, R.layout.widget_pod)

            views.setTextViewText(R.id.widgetTitle, prefs.displayName(live?.modelName))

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

            val switchIntent = PendingIntent.getBroadcast(
                context,
                204,
                Intent(context, PodWidgetProvider::class.java).setAction(ACTION_QUICK_SWITCH),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            views.setOnClickPendingIntent(R.id.widgetSwitchPill, switchIntent)

            val left = live?.left?.percent ?: prefs.lastLeft()
            val leftChg = live?.left?.charging ?: prefs.lastLeftCharging()
            val right = live?.right?.percent ?: prefs.lastRight()
            val rightChg = live?.right?.charging ?: prefs.lastRightCharging()
            val case = live?.caseBattery?.percent ?: prefs.lastCase()
            val caseChg = live?.caseBattery?.charging ?: prefs.lastCaseCharging()

            val model = PodModels.byId(live?.modelId ?: prefs.modelId)
            views.setImageViewResource(
                R.id.widgetLeftIcon,
                if (model?.isSingleHeadset == true) model.singleIcon else (model?.leftIcon ?: R.drawable.pod_pro_left),
            )
            views.setImageViewResource(
                R.id.widgetRightIcon,
                if (model?.isSingleHeadset == true) model.singleIcon else (model?.rightIcon ?: R.drawable.pod_pro_right),
            )
            views.setImageViewResource(
                R.id.widgetCaseIcon,
                if (model?.isSingleHeadset == true) model.singleIcon else (model?.caseIcon ?: R.drawable.pod_pro_case),
            )

            views.setTextViewText(R.id.widgetLeftValue, formatValue(left, leftChg))
            views.setProgressBar(R.id.widgetLeftBar, 100, left.coerceAtLeast(0), false)

            views.setTextViewText(R.id.widgetRightValue, formatValue(right, rightChg))
            views.setProgressBar(R.id.widgetRightBar, 100, right.coerceAtLeast(0), false)

            views.setTextViewText(R.id.widgetCaseValue, formatValue(case, caseChg))
            views.setProgressBar(R.id.widgetCaseBar, 100, case.coerceAtLeast(0), false)

            styleForAppearance(
                views,
                context,
                prefs,
                primary = intArrayOf(
                    R.id.widgetTitle,
                    R.id.widgetAncPill,
                    R.id.widgetLeftValue,
                    R.id.widgetRightValue,
                    R.id.widgetCaseValue,
                ),
                secondary = intArrayOf(
                    R.id.widgetLeftLabel,
                    R.id.widgetRightLabel,
                    R.id.widgetCaseLabel,
                ),
                pill = R.id.widgetAncPill,
            )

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

            val model = PodModels.byId(live?.modelId ?: prefs.modelId)
            views.setImageViewResource(
                R.id.widgetLeftIcon,
                if (model?.isSingleHeadset == true) model.singleIcon else (model?.leftIcon ?: R.drawable.pod_pro_left),
            )
            views.setImageViewResource(
                R.id.widgetRightIcon,
                if (model?.isSingleHeadset == true) model.singleIcon else (model?.rightIcon ?: R.drawable.pod_pro_right),
            )

            views.setTextViewText(R.id.widgetLeftValue, PodWidgetProvider.formatValue(left, leftChg))
            views.setTextViewText(R.id.widgetRightValue, PodWidgetProvider.formatValue(right, rightChg))
            PodWidgetProvider.styleForAppearance(
                views,
                context,
                prefs,
                primary = intArrayOf(R.id.widgetLeftValue, R.id.widgetRightValue),
                secondary = intArrayOf(R.id.widgetLeftLabel, R.id.widgetRightLabel),
                backgroundLight = R.drawable.bg_widget_small_light,
                backgroundDark = R.drawable.bg_widget_small_dark,
            )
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

            val model = PodModels.byId(live?.modelId ?: prefs.modelId)
            views.setImageViewResource(
                R.id.widgetLeftIcon,
                if (model?.isSingleHeadset == true) model.singleIcon else (model?.leftIcon ?: R.drawable.pod_pro_left),
            )
            views.setImageViewResource(
                R.id.widgetRightIcon,
                if (model?.isSingleHeadset == true) model.singleIcon else (model?.rightIcon ?: R.drawable.pod_pro_right),
            )
            views.setImageViewResource(
                R.id.widgetCaseIcon,
                if (model?.isSingleHeadset == true) model.singleIcon else (model?.caseIcon ?: R.drawable.pod_pro_case),
            )

            views.setTextViewText(R.id.widgetLeftValue, PodWidgetProvider.formatValue(left, leftChg))
            views.setTextViewText(R.id.widgetRightValue, PodWidgetProvider.formatValue(right, rightChg))
            views.setTextViewText(R.id.widgetCaseValue, PodWidgetProvider.formatValue(case, caseChg))
            PodWidgetProvider.styleForAppearance(
                views,
                context,
                prefs,
                primary = intArrayOf(
                    R.id.widgetLeftValue,
                    R.id.widgetRightValue,
                    R.id.widgetCaseValue,
                ),
                secondary = intArrayOf(
                    R.id.widgetLeftLabel,
                    R.id.widgetRightLabel,
                    R.id.widgetCaseLabel,
                ),
            )
            views.setOnClickPendingIntent(R.id.widgetRoot, PodWidgetProvider.openAppPendingIntent(context, 203))
            manager.updateAppWidget(id, views)
        }
    }
}
