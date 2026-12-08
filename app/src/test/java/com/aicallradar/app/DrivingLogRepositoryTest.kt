package com.aicallradar.app

import android.content.Context
import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.DrivingLogRepository
import com.aicallradar.app.data.RideEntry
import com.aicallradar.app.data.RidePayment
import com.aicallradar.app.data.ShiftClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Calendar

/** 기기 안 JSONL 저장소 — 중복 방지·수정·삭제·근무일/월 묶기. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DrivingLogRepositoryTest {

    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, hour, minute)
        }.timeInMillis

    private fun entry(
        id: String,
        ts: Long,
        fare: Int = 20000,
        fp: String = "fp-$id",
        payment: String = RidePayment.PREPAID
    ) = RideEntry(
        id = id,
        acceptedAt = ts,
        app = CallApp.KAKAO.id,
        origin = "역삼",
        destination = "판교",
        fare = fare,
        payment = payment,
        commissionPct = if (payment == RidePayment.CASH) 20 else 0,
        fp = fp
    )

    @Before
    fun reset() {
        DrivingLogRepository.resetForTest(ctx)
    }

    @Test
    fun appendsNewRide() {
        assertTrue(DrivingLogRepository.appendIfNew(ctx, entry("a", at(2026, 12, 8, 13, 0))))
        assertEquals(1, DrivingLogRepository.entries(ctx).size)
    }

    @Test
    fun sameFingerprintWithinWindowIsIgnored() {
        val a = entry("a", at(2026, 12, 8, 13, 0))
        assertTrue(DrivingLogRepository.appendIfNew(ctx, a))
        assertFalse(DrivingLogRepository.appendIfNew(ctx, entry("a2", at(2026, 12, 8, 13, 2), fp = a.fp)))
        assertEquals(1, DrivingLogRepository.entries(ctx).size)
    }

    @Test
    fun sameFingerprintAfterWindowIsANewRide() {
        val a = entry("a", at(2026, 12, 8, 13, 0))
        assertTrue(DrivingLogRepository.appendIfNew(ctx, a))
        val later = at(2026, 12, 8, 18, 0)
        assertTrue(
            DrivingLogRepository.appendIfNew(
                ctx,
                entry("b", later, fp = a.fp),
                DrivingLogRepository.DEDUPE_WINDOW_MS
            )
        )
        assertEquals(2, DrivingLogRepository.entries(ctx).size)
    }

    @Test
    fun differentFingerprintIsANewRide() {
        assertTrue(DrivingLogRepository.appendIfNew(ctx, entry("a", at(2026, 12, 8, 13, 0))))
        assertTrue(DrivingLogRepository.appendIfNew(ctx, entry("b", at(2026, 12, 8, 13, 1), fp = "other")))
        assertEquals(2, DrivingLogRepository.entries(ctx).size)
    }

    @Test
    fun updateChangesNetEarnings() {
        val a = entry("a", at(2026, 12, 8, 13, 0), fare = 30000)
        DrivingLogRepository.appendIfNew(ctx, a)
        assertEquals(30000, DrivingLogRepository.entries(ctx).first().net)

        DrivingLogRepository.update(ctx, a.copy(tip = 3000, transit = 2000))
        val saved = DrivingLogRepository.find(ctx, "a")!!
        assertEquals(3000, saved.tip)
        assertEquals(2000, saved.transit)
        assertEquals(31000, saved.net)
    }

    @Test
    fun deleteRemovesTheRide() {
        DrivingLogRepository.appendIfNew(ctx, entry("a", at(2026, 12, 8, 13, 0)))
        assertTrue(DrivingLogRepository.delete(ctx, "a"))
        assertEquals(0, DrivingLogRepository.entries(ctx).size)
    }

    @Test
    fun entriesSurviveReloadFromDisk() {
        DrivingLogRepository.appendIfNew(ctx, entry("a", at(2026, 12, 8, 13, 0)))
        DrivingLogRepository.resetForTest(ctx)
        assertEquals(0, DrivingLogRepository.entries(ctx).size)
        DrivingLogRepository.appendIfNew(ctx, entry("b", at(2026, 12, 8, 14, 0)))
        assertEquals(1, DrivingLogRepository.entries(ctx).size)
        assertEquals("b", DrivingLogRepository.entries(ctx).first().id)
    }

    @Test
    fun lateNightRidesGroupWithThePreviousShiftDay() {
        val night = entry("night", at(2026, 12, 9, 2, 30))
        val noon = entry("noon", at(2026, 12, 8, 12, 30))
        DrivingLogRepository.appendIfNew(ctx, night)
        DrivingLogRepository.appendIfNew(ctx, noon)

        assertEquals("2026-12-08", night.shiftDate)
        assertEquals("2026-12-08", noon.shiftDate)
        assertEquals(2, DrivingLogRepository.byShift(ctx, "2026-12-08").size)
        assertEquals(0, DrivingLogRepository.byShift(ctx, "2026-12-09").size)
    }

    @Test
    fun monthQueryGroupsByShiftDate() {
        DrivingLogRepository.appendIfNew(ctx, entry("dec", at(2026, 12, 8, 14, 0)))
        DrivingLogRepository.appendIfNew(ctx, entry("jan", at(2027, 1, 2, 14, 0), fp = "fp-jan"))
        assertEquals(1, DrivingLogRepository.byMonth(ctx, ShiftClock.monthKey("2026-12-08")).size)
        assertEquals(1, DrivingLogRepository.byMonth(ctx, "2027-01").size)
    }

    @Test
    fun newestRideComesFirst() {
        DrivingLogRepository.appendIfNew(ctx, entry("a", at(2026, 12, 8, 13, 0)))
        DrivingLogRepository.appendIfNew(ctx, entry("b", at(2026, 12, 8, 17, 0), fp = "fp-b"))
        assertEquals("b", DrivingLogRepository.entries(ctx).first().id)
    }
}
