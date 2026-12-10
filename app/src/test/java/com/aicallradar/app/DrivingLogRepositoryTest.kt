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
        // 지문도 다르고 주소도 다른 진짜 다른 콜 — 새 운행이다.
        assertTrue(
            DrivingLogRepository.appendIfNew(
                ctx,
                entry("b", at(2026, 12, 8, 13, 1), fp = "other")
                    .copy(origin = "서초동", destination = "잠실동")
            )
        )
        assertEquals(2, DrivingLogRepository.entries(ctx).size)
    }

    // ------------------- 화면이 다시 그려진 같은 콜 (v1.0.20 사용자 제보: "두 콜씩 잠혀")

    /**
     * 주소 표기·요금 표기가 바뀌며 지문이 새로 나와도 같은 콜이면 한 줄만 남겨야 한다.
     * 16,000원(총액) ↔ 수익 12,800(실수령)은 수수료 20% 차이일 뿐 같은 콜이다.
     */
    @Test
    fun sameCallWithNewFingerprintIsStoredOnce() {
        val t = at(2026, 12, 11, 9, 0)
        assertTrue(
            DrivingLogRepository.appendIfNew(
                ctx,
                entry("a", t, fare = 16000, fp = "fp-a")
                    .copy(origin = "묵동 먹골역", destination = "서울 중랑구 묵동 소망어린이공원")
            )
        )
        assertFalse(
            DrivingLogRepository.appendIfNew(
                ctx,
                entry("b", t + 60_000L, fare = 12800, fp = "fp-b")
                    .copy(origin = "서울 중랑구 묵동 먹골역 7번출구", destination = "서울 중랑구 묵동 소망어린이공원")
            )
        )
        assertEquals(1, DrivingLogRepository.entries(ctx).size)
    }

    /** 같은 동네라도 도착지가 다른 콜(같은 요금)은 새 운행으로 남긴다. */
    @Test
    fun differentDestinationInTheSameWindowIsANewRide() {
        val t = at(2026, 12, 11, 9, 0)
        assertTrue(
            DrivingLogRepository.appendIfNew(
                ctx,
                entry("a", t, fare = 16000, fp = "fp-a")
                    .copy(origin = "묵동 먹골역", destination = "소망어린이공원")
            )
        )
        assertTrue(
            DrivingLogRepository.appendIfNew(
                ctx,
                entry("b", t + 60_000L, fare = 16000, fp = "fp-b")
                    .copy(origin = "묵동 먹골역", destination = "중랑구청")
            )
        )
        assertEquals(2, DrivingLogRepository.entries(ctx).size)
    }

    /** 같은 배정 화면이라도 10분이 지난 콜은 진짜 다음 운행이다. */
    @Test
    fun sameRouteLaterIsANewRide() {
        val t = at(2026, 12, 11, 9, 0)
        assertTrue(
            DrivingLogRepository.appendIfNew(
                ctx,
                entry("a", t, fare = 16000, fp = "fp-a")
                    .copy(origin = "묵동", destination = "소망어린이공원")
            )
        )
        assertTrue(
            DrivingLogRepository.appendIfNew(
                ctx,
                entry("b", t + 60 * 60_000L, fare = 16000, fp = "fp-b")
                    .copy(origin = "묵동", destination = "소망어린이공원")
            )
        )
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

    // ------------------------------------------------ 저장 형식 하위 호환

    @Test
    fun oldSavedRowWithoutNewFieldsStillLoads() {
        val old = org.json.JSONObject(
            "{\"id\":\"a\",\"ts\":1000,\"app\":\"kakao\",\"origin\":\"역삼\",\"destination\":\"판교\"," +
                "\"fare\":30000,\"payment\":\"P\",\"pct\":0,\"insurance\":0,\"tip\":0,\"stopover\":0," +
                "\"transit\":0,\"excluded\":false,\"auto\":true,\"fp\":\"x\"}"
        )
        val e = RideEntry.fromJson(old)
        assertEquals(30000, e.fare)
        assertEquals(0L, e.startedAt)
        assertEquals(0L, e.completedAt)
        assertEquals(null, e.waitMin)
        assertEquals(null, e.pickupDistM)
        assertEquals(null, e.rideDistKm)
        assertEquals(null, e.idleDistKm)
        assertEquals(null, e.lat)
        assertEquals("", e.grade)
        assertEquals(30000, e.net)
    }

    @Test
    fun newFieldsRoundTripThroughJson() {
        val base = at(2026, 12, 8, 19, 0)
        val e = RideEntry(
            id = "a", acceptedAt = base, app = CallApp.KAKAO.id, origin = "역삼", destination = "판교",
            fare = 30000, startedAt = base + 60_000L, completedAt = base + 30 * 60_000L,
            waitMin = 12, pickupDistM = 740, rideDistKm = 9.4, idleDistKm = 1.2,
            grade = "vip", lat = 37.5001, lng = 127.0545
        )
        val back = RideEntry.fromJson(org.json.JSONObject(e.toJson().toString()))
        assertEquals(e, back)
    }

    @Test
    fun savedRowKeepsStageTimesOnDisk() {
        val base = at(2026, 12, 8, 19, 0)
        DrivingLogRepository.appendIfNew(
            ctx,
            RideEntry(
                id = "stage", acceptedAt = base, app = CallApp.KAKAO.id, origin = "역삼", destination = "판교",
                fare = 25000, startedAt = base + 6 * 60_000L, completedAt = base + 40 * 60_000L,
                waitMin = 9, pickupDistM = 420, rideDistKm = 11.3, grade = "rec"
            )
        )
        val back = DrivingLogRepository.find(ctx, "stage")!!
        assertEquals(base + 6 * 60_000L, back.startedAt)
        assertEquals(34, back.rideMin)
        assertEquals(9, back.waitMin)
        assertEquals(11.3, back.rideDistKm!!, 0.001)
        assertEquals("rec", back.grade)
    }
}
