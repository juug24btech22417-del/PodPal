package com.podpal.ui

import com.podpal.data.Prefs
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.WeekFields

/**
 * Weekly Pod Wrapped popup rule: open once when the app is opened on the last
 * day of the week (Sunday). It stays available for that day only and returns
 * on the next Sunday with fresh data.
 */
object WrappedSchedule {

    /** The popup day: Sunday, the last day of the week. */
    val POPUP_DAY: DayOfWeek = DayOfWeek.SUNDAY

    fun isPopupDay(today: LocalDate = LocalDate.now()): Boolean =
        today.dayOfWeek == POPUP_DAY

    /** ISO week key like "2026-W52", so one popup shows per calendar week. */
    fun weekKey(today: LocalDate = LocalDate.now()): String {
        val fields = WeekFields.ISO
        val year = today.get(fields.weekBasedYear())
        val week = today.get(fields.weekOfWeekBasedYear())
        return String.format(java.util.Locale.US, "%04d-W%02d", year, week)
    }

    fun shouldShow(shownWeek: String?, today: LocalDate = LocalDate.now()): Boolean =
        isPopupDay(today) && shownWeek != weekKey(today)

    fun shouldShow(prefs: Prefs, today: LocalDate = LocalDate.now()): Boolean =
        shouldShow(prefs.wrappedPopupShownWeek, today)

    fun markShown(prefs: Prefs, today: LocalDate = LocalDate.now()) {
        prefs.wrappedPopupShownWeek = weekKey(today)
    }
}
