package com.aicallradar.app

import com.aicallradar.app.data.ShiftClock
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * 근무일 경계 — 자정이 아니라 **낮 12시**에서 다음날 11:59 까지가 하루.
 * 밤샘·새벽 운행이 같은 일지에 묶이는지 경계값으로 고정한다.
 */
class ShiftClockTest {

    private val tz = TimeZone.getTimeZone("Asia/Seoul")

    private fun ts(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int = 0): Long =
        Calendar.getInstance(tz).apply {
            clear()
            set(year, month - 1, day, hour, minute, second)
        }.timeInMillis

    @Test
    fun justBeforeNoonBelongsToPreviousShiftDay() {
        assertEquals("2026-12-07", ShiftClock.shiftDate(ts(2026, 12, 8, 11, 59, 59), tz))
    }

    @Test
    fun exactlyNoonStartsANewShiftDay() {
        assertEquals("2026-12-08", ShiftClock.shiftDate(ts(2026, 12, 8, 12, 0), tz))
    }

    @Test
    fun afterMidnightStillBelongsToYesterdayShift() {
        assertEquals("2026-12-07", ShiftClock.shiftDate(ts(2026, 12, 8, 0, 30), tz))
        assertEquals("2026-12-07", ShiftClock.shiftDate(ts(2026, 12, 8, 3, 0), tz))
    }

    @Test
    fun lateEveningStaysOnTheSameShiftDay() {
        assertEquals("2026-12-08", ShiftClock.shiftDate(ts(2026, 12, 8, 23, 59), tz))
    }

    @Test
    fun nextMorningBeforeNoonIsStillTheSameShift() {
        assertEquals("2026-12-08", ShiftClock.shiftDate(ts(2026, 12, 9, 11, 59), tz))
        assertEquals("2026-12-09", ShiftClock.shiftDate(ts(2026, 12, 9, 12, 0), tz))
    }

    @Test
    fun earlyMorningOfNewYearStaysInDecemberShift() {
        assertEquals("2025-12-31", ShiftClock.shiftDate(ts(2026, 1, 1, 9, 0), tz))
    }

    @Test
    fun shiftStartAndEndMatchTheBoundaries() {
        val start = ShiftClock.shiftStartMs("2026-12-08", tz)
        val end = ShiftClock.shiftEndMs("2026-12-08", tz)
        assertEquals("2026-12-08", ShiftClock.shiftDate(start, tz))
        assertEquals("2026-12-07", ShiftClock.shiftDate(start - 1, tz))
        assertEquals("2026-12-08", ShiftClock.shiftDate(end, tz))
        assertEquals("2026-12-09", ShiftClock.shiftDate(end + 1, tz))
    }

    @Test
    fun shiftLabelShowsNoonToNoon() {
        assertEquals("12/08 12:00 ~ 12/09 11:59", ShiftClock.label("2026-12-08", tz))
    }

    @Test
    fun monthHelpers() {
        assertEquals("2026-12", ShiftClock.monthKey("2026-12-08"))
        assertEquals("2026년 12월", ShiftClock.monthLabel("2026-12"))
        assertEquals(31, ShiftClock.daysInMonth("2026-12"))
        assertEquals(28, ShiftClock.daysInMonth("2026-02"))
        assertEquals(29, ShiftClock.daysInMonth("2028-02"))
        assertEquals(2, ShiftClock.firstWeekday("2026-12", tz))   // 2026-12-01 화요일
        assertEquals("2027-01", ShiftClock.addMonth("2026-12", 1))
        assertEquals("2025-12", ShiftClock.addMonth("2026-01", -1))
    }
}
