package com.aicallradar.app

import android.content.Context
import android.view.accessibility.AccessibilityEvent
import com.aicallradar.app.data.DrivingLogRepository
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.RideEntry
import com.aicallradar.app.data.RideTap
import com.aicallradar.app.data.RideTracker
import com.aicallradar.app.data.ScreenLabels
import com.aicallradar.app.parse.RideParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Calendar

/**
 * 배정 → 운행 시작 → 운행 완료 3단계 추적 — 시각·거리·대기를 고정한다.
 *
 * v1.0.32 부터 **운행일지에는 운행을 마친 콜만** 들어간다(사용자 확정 2026-12-12:
 * "운행 일지에 들어가는 건 운행 완료가 돼야 들어가는 거야"). 그래서 배정·운행 시작만으로는
 * 일지가 비어 있고, 완료에서 한 줄이 생긴다. 취소·시작 전 대기 화면 복귀는 0건.
 * 시각은 모두 로컬 시간대의 실제 시각으로 넣는다(근무일 판정이 08시 기준이라서).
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
        RideTracker.resetForTest(ctx)
        Prefs.setLastRideEnd(ctx, null, null, 0L)
    }

    @Test
    fun assignedAndStartedStayOutOfLogUntilCompleted() {
        val assigned = at(18, 24)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), assigned, 37.5, 127.0)
        // 배정만으로는 운행일지에 한 줄도 없다 — 아직 달리지 않았고 취소될 수도 있다.
        assertTrue(DrivingLogRepository.entries(ctx).isEmpty())
        assertEquals(assigned, RideTracker.activeEntry()!!.acceptedAt)

        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.STARTED, null, assigned + 7 * 60_000L, null, null)
        assertTrue("운행 시작만으로는 일지에 넣지 않는다", DrivingLogRepository.entries(ctx).isEmpty())
        assertEquals(assigned + 7 * 60_000L, RideTracker.activeEntry()!!.startedAt)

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
        assertFalse(RideTracker.hasActive())
    }

    @Test
    fun reRenderingTheSameScreenKeepsTheFirstTime() {
        val assigned = at(18, 24)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), assigned, null, null)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), assigned + 3 * 60_000L, null, null)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), assigned + 5 * 60_000L, null, null)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.STARTED, null, assigned + 6 * 60_000L, null, null)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.COMPLETED, null, assigned + 40 * 60_000L, null, null)

        val e = DrivingLogRepository.entries(ctx).single()
        assertEquals(assigned, e.acceptedAt)
    }

    // ------------------------------------------------ 취소·미완료 (v1.0.32)

    @Test
    fun cancelledCallNeverReachesTheLog() {
        val t0 = at(18, 0)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), t0, null, null)
        // 손님이 빼서 배정이 취소됐다.
        RideTracker.onCancelled(ctx, t0 + 3 * 60_000L)

        assertTrue(DrivingLogRepository.entries(ctx).isEmpty())
        assertFalse(RideTracker.hasActive())
    }

    @Test
    fun startedCallCancelledByGuestIsAlsoDropped() {
        val t0 = at(18, 0)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), t0, null, null)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.STARTED, null, t0 + 5 * 60_000L, null, null)
        RideTracker.onCancelled(ctx, t0 + 15 * 60_000L)

        assertTrue("취소된 콜은 일지에 남기지 않는다", DrivingLogRepository.entries(ctx).isEmpty())
    }

    @Test
    fun backToCallWaitingBeforeStartDropsTheCall() {
        val t0 = at(18, 0)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), t0, null, null)
        // 운행 시작 없이 콜 대기 화면으로 돌아옴 — 잡았던 콜은 취소된 것으로 본다.
        RideTracker.onCallWaitingScreen(ctx, t0 + 2 * 60_000L)

        assertTrue(DrivingLogRepository.entries(ctx).isEmpty())
        assertFalse(RideTracker.hasActive())
    }

    @Test
    fun backToCallWaitingWhileRidingCompletesTheLog() {
        val t0 = at(18, 0)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), t0, null, null)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.STARTED, null, t0 + 5 * 60_000L, null, null)
        // `운행 완료` 화면을 못 보고 콜 받기 화면으로 나왔다.
        RideTracker.onCallWaitingScreen(ctx, t0 + 45 * 60_000L)

        val e = DrivingLogRepository.entries(ctx).single()
        assertEquals(t0 + 5 * 60_000L, e.startedAt)
        assertEquals(t0 + 45 * 60_000L, e.completedAt)
        assertEquals(40, e.rideMin)
    }

    @Test
    fun newAssignmentBeforeStartDropsPreviousDraft() {
        val t0 = at(18, 0)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed("fp-1"), t0, null, null)
        // 시작 전에 다음 콜이 배정됐다 — 앞 콜은 기록하지 않는다.
        RideTracker.onScreen(
            ctx, "kakao", RideParser.Stage.ASSIGNED,
            parsed("fp-2", origin = "서초동", destination = "잠실", fare = 22000),
            t0 + 3 * 60_000L, null, null
        )
        assertTrue(DrivingLogRepository.entries(ctx).isEmpty())

        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.STARTED, null, t0 + 5 * 60_000L, null, null)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.COMPLETED, null, t0 + 30 * 60_000L, null, null)
        val e = DrivingLogRepository.entries(ctx).single()
        assertEquals(22000, e.fare)
        assertEquals(t0 + 3 * 60_000L, e.acceptedAt)
    }

    // ----------------------------- 버튼 클릭 (v1.0.32) · 내비 전환은 시작 아님 (v1.0.33)

    @Test
    fun rideStartTapRecordsStartedAtImmediately() {
        val t0 = at(19, 0)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), t0, null, null)
        RideTracker.onStartTap(ctx, "kakao", t0 + 6 * 60_000L)
        assertEquals(t0 + 6 * 60_000L, RideTracker.activeEntry()!!.startedAt)
        // 클릭만으로는 일지에 안 들어간다 — 완료가 와야 한다.
        assertTrue(DrivingLogRepository.entries(ctx).isEmpty())

        RideTracker.onCompleteTap(ctx, "kakao", t0 + 36 * 60_000L)
        val e = DrivingLogRepository.entries(ctx).single()
        assertEquals(t0 + 6 * 60_000L, e.startedAt)
        assertEquals(t0 + 36 * 60_000L, e.completedAt)
        assertEquals(30, e.rideMin)
    }

    @Test
    fun rideCompleteTapFinishesOnlyWhileActive() {
        // 배정 전 클릭 — 아무 일도 없다.
        RideTracker.onCompleteTap(ctx, "kakao", at(19, 0))
        assertTrue(DrivingLogRepository.entries(ctx).isEmpty())

        val t0 = at(19, 10)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), t0, null, null)
        RideTracker.onStartTap(ctx, "kakao", t0 + 2 * 60_000L)
        RideTracker.onCompleteTap(ctx, "kakao", t0 + 22 * 60_000L)
        assertEquals(t0 + 22 * 60_000L, DrivingLogRepository.entries(ctx).single().completedAt)

        // 이미 끝난 콜의 잔여 화면에서 또 눌러도 두 번째 줄이 생기지 않는다.
        RideTracker.onCompleteTap(ctx, "kakao", t0 + 23 * 60_000L)
        assertEquals(1, DrivingLogRepository.entries(ctx).size)
    }

    /**
     * 내비 앱이 화면 앞으로 나와도 운행 시작이 아니다 (v1.0.33).
     *
     * 사용자 확정(2026-12-12 09:11): *"근데 내비는 먼저 켤 수도 있어, 운행 시작하기 전에. 콜 잡고 가면서
     * 손님의 거기 도착지 나오잖아. 그러면 먼저 하거든. 내비를."* — `도착알림` 을 거친콜도 마찬가지다.
     * 운행 시작은 `운행 시작` 버튼을 누르거나 `운행중` 화면을 본 순간에만 찍힌다.
     */
    @Test
    fun navAppInFrontIsNeverARideStart() {
        val t0 = at(19, 30)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), t0, null, null)
        // 배정 직후 `바로 길안내` 로 내비를 열었다.
        navToFront("com.kakao.navi")
        assertEquals(0L, RideTracker.activeEntry()!!.startedAt)

        // 손님에게 가는 길에 도착알림을 보내고 다시 내비로 돌아갔다 — 아직 태우지 않았다.
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), t0 + 8 * 60_000L, null, null)
        navToFront("com.skt.tmap.ku")
        assertEquals("내비 전환은 운행 시작이 아니다", 0L, RideTracker.activeEntry()!!.startedAt)
        assertFalse(RideTracker.hasStarted())
        assertTrue(DrivingLogRepository.entries(ctx).isEmpty())

        // `운행 시작` 버튼을 누른 순간에만 찍힌다.
        RideTracker.onStartTap(ctx, "kakao", t0 + 10 * 60_000L)
        assertEquals(t0 + 10 * 60_000L, RideTracker.activeEntry()!!.startedAt)
        assertTrue(RideTracker.hasStarted())
    }

    /** 접근성 서비스가 받는 그 이벤트 — 내비 앱 창이 앞으로 나온 순간. */
    private fun navToFront(pkg: String) {
        val service = Robolectric.buildService(CallAccessibilityService::class.java).create().get()
        val ev = AccessibilityEvent.obtain()
        ev.eventType = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ev.packageName = pkg
        service.onAccessibilityEvent(ev)
    }

    @Test
    fun clickLabelsAreMatchedOnTheButtonOnly() {
        assertEquals(RideTap.Kind.STARTED, RideTap.kindOf("밀어서 운행시작"))
        assertEquals(RideTap.Kind.STARTED, RideTap.kindOf("운행 시작"))
        assertEquals(RideTap.Kind.STARTED, RideTap.kindOf("탑승완료"))
        assertEquals(RideTap.Kind.STARTED, RideTap.kindOf("픽업 완료"))
        assertEquals(RideTap.Kind.COMPLETED, RideTap.kindOf("운행 완료"))
        assertEquals(RideTap.Kind.COMPLETED, RideTap.kindOf("운행종료"))
        assertEquals(RideTap.Kind.COMPLETED, RideTap.kindOf("완료처리"))
        // 도착알림은 운행 시작이 아니다.
        assertEquals(RideTap.Kind.ARRIVED, RideTap.kindOf("밀어서 고객에게 도착알림"))
        assertEquals(RideTap.Kind.ARRIVED, RideTap.kindOf("도착알림"))
        // 화면 글자·다른 버튼은 버튼으로 보지 않는다.
        assertNull(RideTap.kindOf("배정 완료"))
        assertNull(RideTap.kindOf("배정취소"))
        assertNull(RideTap.kindOf("정산내역"))
        assertNull(RideTap.kindOf(""))
        // 여러 글자가 한 번에 와도 완료 > 시작 > 도착 순으로 강한 쪽을 고른다.
        assertEquals(RideTap.Kind.COMPLETED, RideTap.kindOfAll(listOf("운행시작", "운행 완료")))
        assertEquals(RideTap.Kind.STARTED, RideTap.kindOfAll(listOf("도착알림", "밀어서 운행시작")))
    }

    @Test
    fun navPackageIsRecognised() {
        assertTrue(RideTap.isNavApp("com.skt.tmap.ku"))
        assertTrue(RideTap.isNavApp("com.locnall.KimGiSa"))
        assertTrue(RideTap.isNavApp("com.kakao.navi"))
        assertTrue(RideTap.isNavApp("com.nhn.android.nmap"))
        assertFalse(RideTap.isNavApp("com.kakao.wheel.driver"))
    }

    // ------------------------------------------------ 화면 글자 판정 (v1.0.32)

    @Test
    fun callWaitingScreenIsRecognisedFromRealCapture() {
        // 2026-12-12 실기기 캡처 IMG_8956 의 콜 대기 화면.
        val waiting = listOf(
            "콜 찾기 종료", "메뉴", "서울 송파구 방이동 64 GS25 방이중앙점",
            "프로 단독배정 적용중…", "남은시간 39분 24초", "귀가지원콜", "강남구 자동수락 중",
            "단독배정권", "적용 중", "선호도착지", "14개", "이벤트", "참여가능",
            "콜 수요 지도", "나의 예약", "0건", "콜 리스트"
        )
        assertTrue(ScreenLabels.isCallWaitingScreen(waiting))
        assertTrue(ScreenLabels.isCallWaitingScreen(listOf("콜찾기종료")))
        assertFalse(ScreenLabels.isCallWaitingScreen(listOf("배정 완료", "배정취소", "메뉴")))
    }

    @Test
    fun cancellationNoticeIgnoresTheCancelButton() {
        // 배정 완료 화면에는 `배정취소` 버튼이 늘 떠 있다 — 이것은 취소가 아니다.
        assertFalse(ScreenLabels.isCancellationNotice(listOf("배정 완료", "배정취소", "메뉴")))
        assertFalse(ScreenLabels.isCancellationNotice(listOf("배정취소가능")))
        assertTrue(ScreenLabels.isCancellationNotice(listOf("배정이 취소되었습니다")))
        assertTrue(ScreenLabels.isCancellationNotice(listOf("고객이 콜을 취소했습니다")))
        assertTrue(ScreenLabels.isCancellationNotice(listOf("배차취소 완료")))
    }

    @Test
    fun arrivalNoticeScreenIsNotRideStart() {
        // `도착알림` 화면은 배정 화면이다 — 운행 시작도 완료도 아니다.
        val t0 = at(18, 0)
        track(rideScreen(), "kakao", RideParser.Stage.ASSIGNED, t0)
        track(rideScreen("도착알림 완료", "출발지 도착", "대기중"), "kakao", RideParser.Stage.ASSIGNED, t0 + 8 * 60_000L)
        assertEquals(0L, RideTracker.activeEntry()!!.startedAt)
        assertFalse(RideTracker.hasStarted())
    }

    // ------------------------------------------------ 거리·대기

    @Test
    fun nextRideGetsWaitAndIdleDistance() {
        val first = at(18, 24)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed("fp-1"), first, 37.5000, 127.0500)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.STARTED, null, first + 7 * 60_000L, null, null)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.COMPLETED, null, first + 73 * 60_000L, null, null)
        assertEquals(1, DrivingLogRepository.entries(ctx).size)

        // 완료 지점에서 약 1.1km 떨어진 자리에서 22분 뒤 다음 콜
        RideTracker.onFix(37.5100, 127.0500)
        val second = first + (73 + 22) * 60_000L
        RideTracker.onScreen(
            ctx, "kakao", RideParser.Stage.ASSIGNED,
            parsed("fp-2", origin = "서초동", destination = "잠실"), second, 37.5100, 127.0500
        )
        // 두 번째 콜도 아직 일지에 없다.
        assertEquals(1, DrivingLogRepository.entries(ctx).size)

        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.STARTED, null, second + 5 * 60_000L, null, null)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.COMPLETED, null, second + 40 * 60_000L, null, null)

        val rides = DrivingLogRepository.entries(ctx).sortedBy { it.acceptedAt }
        assertEquals(2, rides.size)
        assertEquals(22, rides[1].waitMin)
        assertTrue((rides[1].idleDistKm ?: 0.0) > 1.0)
    }

    @Test
    fun newAssignmentClosesThePreviousStartedRide() {
        val first = at(18, 0)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed("fp-1"), first, null, null)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.STARTED, null, first + 5 * 60_000L, null, null)
        // 완료 화면을 못 본 채 **다른 콜**이 배정됐다 — 운행을 시작했던 앞 콜은 마지막으로 본 시각에 끝난다.
        RideTracker.onScreen(
            ctx, "kakao", RideParser.Stage.ASSIGNED,
            parsed("fp-2", origin = "서초동", destination = "잠실", fare = 22000),
            first + 40 * 60_000L, null, null
        )

        val rides = DrivingLogRepository.entries(ctx).sortedBy { it.acceptedAt }
        assertEquals(1, rides.size)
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
        track(rideScreen("운행중"), "kakao", RideParser.Stage.STARTED, t0 + 6 * 60_000L)
        track(
            listOf("운행종료", "정산내역", "묵동", "소망어린이공원", "현금 | 확정", "16,000원"),
            "kakao", RideParser.Stage.COMPLETED, t0 + 30 * 60_000L
        )

        val e = DrivingLogRepository.entries(ctx).single()
        assertEquals(t0, e.acceptedAt)
        assertEquals(12800, e.fare)
        assertEquals(t0 + 6 * 60_000L, e.startedAt)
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
        assertTrue("아직 운행을 마치지 않았으니 일지는 비어 있다", DrivingLogRepository.entries(ctx).isEmpty())
        assertEquals(t0, RideTracker.activeEntry()!!.acceptedAt)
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
        assertEquals(1, rides.size)
        assertEquals(16000, rides[0].fare)
        assertTrue(rides[0].completedAt > 0L)

        // 두 번째 콜을 마치면 그때 두 줄이 된다.
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.STARTED, null, t0 + 45 * 60_000L, null, null)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.COMPLETED, null, t0 + 70 * 60_000L, null, null)
        val after = DrivingLogRepository.entries(ctx).sortedBy { it.acceptedAt }
        assertEquals(2, after.size)
        assertEquals(24000, after[1].fare)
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
    fun rideStartedWithoutCompletionStaysOutOfLog() {
        val assigned = at(20, 0)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), assigned, null, null)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.STARTED, null, assigned + 4 * 60_000L, null, null)

        assertTrue("완료 전에는 일지에 없다", DrivingLogRepository.entries(ctx).isEmpty())
        val draft: RideEntry = RideTracker.activeEntry()!!
        assertNotNull(draft.startedAt)
        assertEquals(4, draft.moveMin)
        assertTrue(RideTracker.hasActive())
        assertTrue(RideTracker.hasStarted())
    }

    @Test
    fun firstRideOfShiftHasNoWait() {
        val assigned = at(18, 24)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), assigned, null, null)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.STARTED, null, assigned + 5 * 60_000L, null, null)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.COMPLETED, null, assigned + 35 * 60_000L, null, null)
        val e: RideEntry = DrivingLogRepository.entries(ctx).single()
        assertNull(e.waitMin)
        assertEquals("normal", e.grade)
    }

    /** 앱이 다시 떠도(서비스 재시작) 운행 중이던 콜을 이어 마무리한다 — 임시 추적 한 칸. */
    @Test
    fun draftSurvivesServiceRestart() {
        // 초안은 12시간이 지나면 버리므로 '방금 잡은 콜' 로 넣는다.
        val t0 = System.currentTimeMillis() - 40 * 60_000L
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.ASSIGNED, parsed(), t0, null, null)
        RideTracker.onScreen(ctx, "kakao", RideParser.Stage.STARTED, null, t0 + 3 * 60_000L, null, null)

        // 프로세스가 다시 떠서 메모리 상태를 잃었다고 가정.
        RideTracker.resetForTest(null)
        RideTracker.attach(ctx)
        val resumed = RideTracker.activeEntry()
        assertNotNull("임시 추적은 파일에서 되살아난다", resumed)
        assertEquals(t0, resumed!!.acceptedAt)
        assertEquals(t0 + 3 * 60_000L, resumed.startedAt)

        RideTracker.onCompleteTap(ctx, "kakao", t0 + 40 * 60_000L)
        val e = DrivingLogRepository.entries(ctx).single()
        assertEquals(t0, e.acceptedAt)
        assertEquals(t0 + 40 * 60_000L, e.completedAt)
    }
}
