package com.aicallradar.app

import android.content.Context
import com.aicallradar.app.data.DrivingLogRepository
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.RideEntry
import com.aicallradar.app.data.RideTracker
import com.aicallradar.app.parse.RideParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Calendar
import kotlin.math.abs

/**
 * 배정 → 운행 시작 → 운행 완료 3단계 추적 — 시각·거리·대기 계산을 고정한다.
 * 시각은 모두 로컬 시간대의 실제 시각으로 넣는다(근무일 판정이 12시 기준이라서).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RideTrackerTest {

    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    private fun at(hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            clear()
            set(2026, 11, 9, hour, minute) // 2026-12-09
        }.timeInMillis

    private fun parsed(
        fp: String = "fp-1",
        origin: String = "역삼동",
        destination: String = "판교",
        fare: Int = 30000,
        grade: String = "normal"
    ) = RideParser.ParsedRide(
        app = "kakao",
        origin = origin,
        destination = destination,
        fare = fare,
        payment = "P",
        commissionPct = 0,
        badges = emptyList(),
        fp = fp,
        raw = "",
        stage = RideParser.Stage.ASSIGNED,
        grade = grade
    )

    @Before
    fun reset() {
        DrivingLogRepository.resetForTest(ctx)
        RideTracker.resetForTest()
        Prefs.setLastRideEnd(ctx, null, null, 0L)
    }

    @Test
    fun recordsAssignedStartedAndCompletedTimes() {
        val assigned = at(18, 24)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), assigned, 37.5, 127.0)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.STARTED, null, assigned + 7 * 60_000L, 37.5, 127.0)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.COMPLETED, null, assigned + 73 * 60_000L, 37.5, 127.0)

        val e = DrivingLogRepository.entries(ctx).single()
        assertEquals(assigned, e.acceptedAt)
        assertEquals(assigned + 7 * 60_000L, e.startedAt)
        assertEquals(assigned + 73 * 60_000L, e.completedAt)
        assertEquals(7, e.moveMin)
        assertEquals(66, e.rideMin)
        assertEquals(73, e.totalMin)
        assertEquals("normal", e.grade)
        assertEquals(37.5, e.lat!!, 0.0001)
    }

    @Test
    fun reRenderingTheSameScreenKeepsTheFirstTime() {
        val assigned = at(18, 24)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), assigned, null, null)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), assigned + 3 * 60_000L, null, null)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), assigned + 5 * 60_000L, null, null)

        val e = DrivingLogRepository.entries(ctx).single()
        assertEquals(assigned, e.acceptedAt)
    }

    @Test
    fun nextRideGetsWaitAndIdleDistance() {
        val first = at(18, 24)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed("fp-1"), first, 37.5000, 127.0500)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.STARTED, null, first + 7 * 60_000L, null, null)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.COMPLETED, null, first + 73 * 60_000L, null, null)

        // 완료 지점에서 약 1.1km 떨어진 자리에서 22분 뒤 다음 콜
        RideTracker.onFix(37.5100, 127.0500)
        val second = first + (73 + 22) * 60_000L
        RideTracker.onScreen(
            ctx, "kakao", RideParser.Stage.ASSIGNED,
            parsed("fp-2", origin = "서초동", destination = "잠실"), second, 37.5100, 127.0500
        )

        val rides = DrivingLogRepository.entries(ctx).sortedBy { it.acceptedAt }
        assertEquals(2, rides.size)
        assertEquals(22, rides[1].waitMin)
        assertTrue((rides[1].idleDistKm ?: 0.0) > 1.0)
    }

    @Test
    fun newAssignmentClosesThePreviousRide() {
        val first = at(18, 0)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed("fp-1"), first, null, null)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.STARTED, null, first + 5 * 60_000L, null, null)
        // 완료 화면을 못 본 채 다음 콜이 배정됐다 — 앞 콜은 마지막으로 본 시각에 끝난 것으로 확정.
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed("fp-2"), first + 40 * 60_000L, null, null)

        val rides = DrivingLogRepository.entries(ctx).sortedBy { it.acceptedAt }
        assertEquals(2, rides.size)
        assertTrue(rides[0].completedAt > 0L)
        // 완료 화면을 못 봤으니 '마지막으로 그 콜 화면을 본 시각'(운행 시작 18:05)에 끝난 것으로 본다.
        assertEquals(5, rides[0].totalMin)
    }

    @Test
    fun distancesAccumulateWhileRideIsActive() {
        val assigned = at(19, 0)
        RideTracker.onFix(37.5000, 127.0500)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), assigned, 37.5000, 127.0500)
        // 배정 지점에서 약 300m 이동
        RideTracker.onFix(37.5027, 127.0500)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.STARTED, null, assigned + 5 * 60_000L, null, null)
        // 운행 2km
        RideTracker.onFix(37.5207, 127.0500)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.COMPLETED, null, assigned + 30 * 60_000L, null, null)

        val e = DrivingLogRepository.entries(ctx).single()
        val pickup = e.pickupDistM ?: 0
        assertEquals(300.0, pickup.toDouble(), 40.0)
        assertEquals(2.0, e.rideDistKm ?: 0.0, 0.15)
    }

    @Test
    fun jumpyFixIsNotCounted() {
        RideTracker.onFix(37.5000, 127.0500)
        RideTracker.onFix(38.5000, 129.0000) // 수십 km 튄 좌표 — 버린다
        assertTrue(RideTracker.pathMeters() < 1.0)
    }

    @Test
    fun screenWithoutCompletionIsLeftOpen() {
        val assigned = at(20, 0)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), assigned, null, null)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.STARTED, null, assigned + 4 * 60_000L, null, null)

        val e = DrivingLogRepository.entries(ctx).single()
        assertEquals(0L, e.completedAt)
        assertNull(e.rideMin)
        assertNotNull(e.startedAt)
        assertEquals(4, e.moveMin)
    }

    @Test
    fun firstRideOfShiftHasNoWait() {
        val assigned = at(18, 24)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), assigned, null, null)
        val e: RideEntry = DrivingLogRepository.entries(ctx).single()
        assertNull(e.waitMin)
        assertEquals("normal", e.grade)
    }
}
