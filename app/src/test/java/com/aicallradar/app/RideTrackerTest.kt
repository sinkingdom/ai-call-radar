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
        // 완료 화면을 못 본 채 **다른 콜**이 배정됐다 — 앞 콜은 마지막으로 본 시각에 끝난 것으로 확정.
        RideTracker.onScreen(
            ctx, "kakao", RideParser.Stage.ASSIGNED,
            parsed("fp-2", origin = "서초동", destination = "잠실", fare = 22000),
            first + 40 * 60_000L, null, null
        )

        val rides = DrivingLogRepository.entries(ctx).sortedBy { it.acceptedAt }
        assertEquals(2, rides.size)
        assertTrue(rides[0].completedAt > 0L)
        // 완료 화면을 못 봤으니 '마지막으로 그 콜 화면을 본 시각'(운행 시작 18:05)에 끝난 것으로 본다.
        assertEquals(5, rides[0].totalMin)
    }

    // ------------------------------------- 화면이 다시 그려진 같은 콜 (v1.0.20)

    /** 카카오 T 대리 배정 화면 — 2026-12-10 실기기 캡처(묵동 먹골역 → 소망어린이공원, 현금 16,000원). */
    private fun rideScreen(vararg extra: String): List<String> = listOf(
        "배정 완료", "배정취소", "메뉴",
        "묵동", "먹골역 7호선 7번출구", "∨",
        "서울 중랑구 묵동", "소망어린이공원",
        "현금 | 확정", "16,000원", "수익 12,800",
        "고객과 통화", "고객과 메시지", "고객과 만날 장소 길찾기"
    ) + extra

    private fun track(texts: List<String>, appId: String, stage: RideParser.Stage, atMs: Long) {
        val ride = RideParser.parse(texts, appId, atMs)
        RideTracker.onScreen(ctx, appId, stage, ride, atMs, null, null)
    }

    /**
     * 한 콜을 잡았는데 화면이 다시 그려지며 요금 표기(총액 16,000 ↔ 실수령 12,800)와
     * 주소 표기가 달라져도 운행일지는 한 건이어야 한다(사용자 제보: "리콜씩 리콜씩 잠히는 것 같아").
     */
    @Test
    fun reRenderedScreenKeepsOneRide() {
        val t0 = at(18, 0)
        track(rideScreen(), "kakao", RideParser.Stage.ASSIGNED, t0)
        val second = listOf(
            "배정 완료", "묵동", "먹골역 7호선 7번출구", "바로 길안내", "∨",
            "서울 중랑구 묵동", "소망어린이공원", "바로 길안내",
            "현금 | 확정", "수익 12,800"
        )
        track(second, "kakao", RideParser.Stage.ASSIGNED, t0 + 60_000L)

        val e = DrivingLogRepository.entries(ctx).single()
        assertEquals(t0, e.acceptedAt)
        assertEquals(12800, e.fare)
    }

    /**
     * 배정 5분 뒤 `고객에게 도착알림`을 누른 화면 — 콜을 또 잡으면 안 되고, 운행 완료도 아니다.
     * `trackedSameCall` 이 그 콜을 알려 주어 접근성 서비스가 `수신 콜` 에도 넣지 않는다.
     */
    @Test
    fun arrivalAlertFiveMinutesLaterAddsNothing() {
        val t0 = at(18, 0)
        track(rideScreen(), "kakao", RideParser.Stage.ASSIGNED, t0)
        val arrival = rideScreen("도착알림", "도착알림 완료", "출발지 도착", "대기중", "고객에게 도착알림")

        // 서비스는 운행일지를 갱신하기 전에 이 화면이 이미 잠은 콜인지 먼저 본다.
        val tracked = RideTracker.trackedSameCall(ctx, "kakao", arrival, t0 + 5 * 60_000L)
        assertNotNull(tracked)
        assertEquals(t0, tracked!!.acceptedAt)
        assertEquals(0L, tracked.completedAt)

        track(arrival, "kakao", RideParser.Stage.ASSIGNED, t0 + 5 * 60_000L)
        val e = DrivingLogRepository.entries(ctx).single()
        assertEquals(t0, e.acceptedAt)
        assertEquals(0L, e.completedAt)
    }

    /** 처음 잠는 화면이면 추적 중인 콜이 없다 — 접근성 서비스가 수신 콜 1건을 남길 수 있어야 한다. */
    @Test
    fun firstAssignmentIsNotYetTracked() {
        val t0 = at(18, 0)
        assertNull(RideTracker.trackedSameCall(ctx, "kakao", rideScreen(), t0))
        track(rideScreen(), "kakao", RideParser.Stage.ASSIGNED, t0)
        assertNotNull(RideTracker.trackedSameCall(ctx, "kakao", rideScreen(), t0 + 30_000L))
    }

    /** 진짜 다음 콜은 따로 남는다 — 앞 콜과 요금·주소가 다른 경우. */
    @Test
    fun genuinelyDifferentCallAfterFinishIsRecorded() {
        val t0 = at(18, 0)
        track(rideScreen(), "kakao", RideParser.Stage.ASSIGNED, t0)
        track(rideScreen("운행중"), "kakao", RideParser.Stage.STARTED, t0 + 6 * 60_000L)
        track(listOf("운행종료", "정산내역", "묵동", "소망어린이공원", "현금 | 확정", "16,000원"),
            "kakao", RideParser.Stage.COMPLETED, t0 + 30 * 60_000L)
        track(
            listOf(
                "배정 완료", "묵동", "중랑구청 앞", "∨", "서울 강남구 역삼동", "테헤란로 123",
                "현금 | 확정", "24,000원"
            ),
            "kakao", RideParser.Stage.ASSIGNED, t0 + 40 * 60_000L
        )

        val rides = DrivingLogRepository.entries(ctx).sortedBy { it.acceptedAt }
        assertEquals(2, rides.size)
        assertEquals(16000, rides[0].fare)
        assertEquals(24000, rides[1].fare)
        assertTrue(rides[0].completedAt > 0L)
    }

    /** `운행종료` 화면을 여러 번 봐도, 종료 직후 잠은 화면이 또 읽혀도 한 건만 남는다. */
    @Test
    fun repeatedFinishScreensAddNoSecondRide() {
        val t0 = at(18, 0)
        track(rideScreen(), "kakao", RideParser.Stage.ASSIGNED, t0)
        track(rideScreen("운행중"), "kakao", RideParser.Stage.STARTED, t0 + 6 * 60_000L)
        val finish = listOf("운행종료", "정산내역", "묵동", "소망어린이공원", "현금 | 확정", "16,000원")
        track(finish, "kakao", RideParser.Stage.COMPLETED, t0 + 30 * 60_000L)
        track(finish, "kakao", RideParser.Stage.COMPLETED, t0 + 31 * 60_000L)
        // 운행종료 뒤 정산 화면에 남아 있던 배정 표시가 다시 읽힌 경우
        track(rideScreen(), "kakao", RideParser.Stage.ASSIGNED, t0 + 32 * 60_000L)

        val e = DrivingLogRepository.entries(ctx).single()
        assertEquals(t0, e.acceptedAt)
        assertTrue(e.completedAt > 0L)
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
