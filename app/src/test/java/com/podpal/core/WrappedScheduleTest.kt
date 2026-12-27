package com.podpal.core

import com.podpal.ui.WrappedSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WrappedScheduleTest {

    @Test
    fun showsOnlyOnSunday() {
        // 2026-12-26 is Saturday, 2026-12-27 is Sunday.
        assertFalse(WrappedSchedule.isPopupDay(LocalDate.of(2026, 12, 26)))
        assertTrue(WrappedSchedule.isPopupDay(LocalDate.of(2026, 12, 27)))
        // The next day (Monday) the card is gone.
        assertFalse(WrappedSchedule.isPopupDay(LocalDate.of(2026, 12, 28)))
        assertTrue(WrappedSchedule.shouldShow(null, LocalDate.of(2026, 12, 27)))
    }

    @Test
    fun hidesAfterShownForSameWeek() {
        val sunday = LocalDate.of(2026, 12, 27)
        val key = WrappedSchedule.weekKey(sunday)
        assertFalse(WrappedSchedule.shouldShow(key, sunday))
        // Monday and later days of the same week stay hidden.
        assertFalse(WrappedSchedule.shouldShow(null, LocalDate.of(2026, 12, 28)))
        assertFalse(WrappedSchedule.shouldShow(null, LocalDate.of(2027, 1, 2)))
    }

    @Test
    fun appearsAgainNextSundayWithNewWeekKey() {
        val sunday = LocalDate.of(2026, 12, 27)
        val nextSunday = LocalDate.of(2027, 1, 3)
        val key = WrappedSchedule.weekKey(sunday)
        assertEquals("2026-W52", key)
        assertTrue(WrappedSchedule.shouldShow(key, nextSunday))
        assertTrue(key != WrappedSchedule.weekKey(nextSunday))
    }
}
