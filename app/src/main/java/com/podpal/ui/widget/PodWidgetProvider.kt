package com.podpal.ui.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.podpal.R
import com.podpal.data.Prefs
import com.podpal.ui.MainActivity

/** Home screen widget mirroring the last known readings. */
class PodWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) update(context, manager, id)
    }

    companion object {

        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, PodWidgetProvider::class.java),
            )
            for (id in ids) update(context, manager, id)
        }

        private fun update(context: Context, manager: AppWidgetManager, id: Int) {
            val prefs = Prefs(context)
            val views = RemoteViews(context.packageName, R.layout.widget_pod)

            views.setTextViewText(R.id.widgetTitle, prefs.lastName())
            bindRow(
                views,
                labelId = R.id.widgetLeftLabel,
                barId = R.id.widgetLeftBar,
                valueId = R.id.widgetLeftValue,
                label = "L",
                percent = prefs.lastLeft(),
                charging = prefs.lastLeftCharging(),
            )
            bindRow(
                views,
                labelId = R.id.widgetRightLabel,
                barId = R.id.widgetRightBar,
                valueId = R.id.widgetRightValue,
                label = "R",
                percent = prefs.lastRight(),
                charging = prefs.lastRightCharging(),
            )
            bindRow(
                views,
                labelId = R.id.widgetCaseLabel,
                barId = R.id.widgetCaseBar,
                valueId = R.id.widgetCaseValue,
                label = "Case",
                percent = prefs.lastCase(),
                charging = prefs.lastCaseCharging(),
            )

            val intent = PendingIntent.getActivity(
                context,
                200,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            views.setOnClickPendingIntent(R.id.widgetRoot, intent)

            manager.updateAppWidget(id, views)
        }

        private fun bindRow(
            views: RemoteViews,
            labelId: Int,
            barId: Int,
            valueId: Int,
            label: String,
            percent: Int,
            charging: Boolean,
        ) {
            val known = percent >= 0
            views.setTextViewText(labelId, label)
            views.setTextViewText(
                valueId,
                when {
                    !known -> "—"
                    charging -> "$percent% ⚡"
                    else -> "$percent%"
                },
            )
            views.setProgressBar(barId, 100, if (known) percent else 0, !known)
        }
    }
}
