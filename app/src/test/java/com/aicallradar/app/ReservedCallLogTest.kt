package com.aicallradar.app

import android.content.Context
import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.CallLogStore
import com.aicallradar.app.data.CallRecord
import com.aicallradar.app.data.DrivingLogRepository
import com.aicallradar.app.data.LogCleanup
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.RideEntry
import com.aicallradar.app.data.RidePayment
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

/**
 * 예약콜 목록이 남긴 가짜 기록 정리와 등급 이어받기 (v1.0.28).
 *
 * 사용자 스크린샷(2026-12-12 `IMG_8948`)의 `52건 · 1,616,208원` 안에는
 * `프리미엄 → 예약콜 리스트`, `신사동 → 예약콜 리스트` 같은 줄이 섞여 있었다.
 * 새 버전은 그런 줄을 만들지 않고, 폰에 이미 쌓인 줄은 업데이트 뒤 한 번 지운다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReservedCallLogTest {

    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    private fun at(hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            clear()
            set(2026, 11, 12, hour, minute) // 2026-12-12
        }.timeInMillis

    private fun ride(
        id: String,
        ts: Long,
        origin: String,
        destination: String,
        fare: Int = 20000,
        auto: Boolean = true
    ) = RideEntry(
        id = id,
        acceptedAt = ts,
        app = CallApp.KAKAO.id,
        origin = origin,
        destination = destination,
        fare = fare,
        payment = RidePayment.PREPAID,
        commissionPct = 0,
        fp = "fp-$id",
        auto = auto
    )

    private fun call(
        id: String,
        ts: Long,
        type: String,
        origin: String,
        destination: String,
        fare: Int
    ) = CallRecord(
        id = id,
        receivedAt = ts,
        eventAt = ts,
        pkg = "com.kakao.wheel.driver",
        app = CallApp.KAKAO.id,
        type = type,
        origin = origin,
        destination = destination,
        fare = fare,
        isCash = false,
        netFare = fare,
        badges = emptyList(),
        fp = "fp-$id",
        zoneId = "unknown",
        raw = ""
    )

    @Before
    fun reset() {
        DrivingLogRepository.resetForTest(ctx)
        CallLogStore.resetForTest(ctx)
        RideTracker.resetForTest()
        LogCleanup.resetForTest(ctx)
        Prefs.setLastRideEnd(ctx, null, null, 0L)
    }

    // ------------------------------------------------------- 가짜 운행 지우기

    @Test
    fun reservedListRowsArePurgedAndRealRidesStay() {
        DrivingLogRepository.appendIfNew(ctx, ride("fake1", at(3, 4), "프리미엄", "예약콜 리스트", 21120))
        DrivingLogRepository.appendIfNew(ctx, ride("fake2", at(3, 50), "신사동", "예약콜 리스트", 21600))
        DrivingLogRepository.appendIfNew(
            ctx, ride("real", at(8, 17), "논현동", "KIRINHILLS", 19300)
        )
        assertEquals(3, DrivingLogRepository.entries(ctx).size)

        val removed = DrivingLogRepository.purgeReservedFakeRows(ctx)

        assertEquals(2, removed)
        val left = DrivingLogRepository.entries(ctx)
        assertEquals(1, left.size)
        assertEquals("real", left.first().id)
    }

    @Test
    fun manualRowIsNeverPurged() {
        DrivingLogRepository.appendIfNew(
            ctx, ride("manual", at(3, 4), "프리미엄", "예약콜 리스트", 21120, auto = false)
        )
        assertEquals(0, DrivingLogRepository.purgeReservedFakeRows(ctx))
        assertEquals(1, DrivingLogRepository.entries(ctx).size)
    }

    @Test
    fun reservedListCallsArePurgedFromTheCallLog() {
        CallLogStore.append(ctx, call("c1", at(3, 4), "partner", "프리미엄", "예약콜 리스트", 21120))
        CallLogStore.append(ctx, call("c2", at(8, 17), "vip", "논현동", "KIRINHILLS", 19300))

        assertEquals(1, CallLogStore.purgeReservedFakeCalls(ctx))
        val left = CallLogStore.recent(ctx)
        assertEquals(1, left.size)
        assertEquals("c2", left.first().id)
    }

    /** 업데이트 뒤 정리는 **판당 한 번**만 돈다 — 다음 실행에서 새 기록까지 지우지 않는다. */
    @Test
    fun cleanupRunsOnceAndRemembers() {
        DrivingLogRepository.appendIfNew(ctx, ride("fake", at(3, 4), "프리미엄", "예약콜 리스트", 21120))
        assertTrue(LogCleanup.ensureMigrated(ctx) > 0)
        assertEquals(0, DrivingLogRepository.entries(ctx).size)

        // 정리 뒤에 생긴 줄은 다음 실행에서 건드리지 않는다(이 버전은 가짜 줄을 만들지 않지만,
        // 표시가 실제로 서는지 확인한다).
        DrivingLogRepository.appendIfNew(ctx, ride("fake2", at(3, 50), "프리미엄", "예약콜 리스트", 21600))
        assertEquals(0, LogCleanup.ensureMigrated(ctx))
        assertEquals(1, DrivingLogRepository.entries(ctx).size)
    }

    // ------------------------------------------------------- 등급 이어받기

    /** 배정 완료 화면에는 등급 글자가 없다 — 같은 콜의 수신 콜 기록(프리미엄)을 이어받는다. */
    @Test
    fun rideInheritsTheGradeFromTheCallRecord() {
        val t = at(18, 0)
        CallLogStore.append(ctx, call("c1", t - 20_000L, "vip", "역삼동", "판교", 30000))

        val screen = listOf(
            "배정 완료", "배정취소", "메뉴",
            "출발", "역삼동", "도착", "판교",
            "카드 | 확정 | 30,000"
        )
        val parsed = RideParser.parse(screen, CallApp.KAKAO.id, t)
        assertNotNull(parsed)
        assertTrue("배정 화면에는 등급 배지가 없다", !parsed!!.gradeFromScreen)

        RideTracker.onScreen(ctx, CallApp.KAKAO.id, RideParser.Stage.ASSIGNED, parsed, t, null, null)
        // v1.0.32 — 운행일지는 완료해야 한 줄이 생긴다.
        RideTracker.onScreen(ctx, CallApp.KAKAO.id, RideParser.Stage.STARTED, null, t + 5 * 60_000L, null, null)
        RideTracker.onScreen(ctx, CallApp.KAKAO.id, RideParser.Stage.COMPLETED, null, t + 30 * 60_000L, null, null)

        val e = DrivingLogRepository.entries(ctx).single()
        assertEquals("vip", e.grade)
    }

    /** 배정 화면에 등급 배지가 찍혀 있으면 그 화면의 등급이 우선이다. */
    @Test
    fun gradeOnTheScreenWinsOverTheRecord() {
        val t = at(18, 0)
        CallLogStore.append(ctx, call("c1", t - 20_000L, "normal", "역삼동", "판교", 30000))

        val screen = listOf(
            "배정 완료", "배정취소", "메뉴", "프리미엄",
            "출발", "역삼동", "도착", "판교",
            "카드 | 확정 | 30,000"
        )
        val parsed = RideParser.parse(screen, CallApp.KAKAO.id, t)!!
        RideTracker.onScreen(ctx, CallApp.KAKAO.id, RideParser.Stage.ASSIGNED, parsed, t, null, null)
        RideTracker.onScreen(ctx, CallApp.KAKAO.id, RideParser.Stage.STARTED, null, t + 5 * 60_000L, null, null)
        RideTracker.onScreen(ctx, CallApp.KAKAO.id, RideParser.Stage.COMPLETED, null, t + 30 * 60_000L, null, null)

        assertEquals("vip", DrivingLogRepository.entries(ctx).single().grade)
    }

    /** 다른 동네·다른 요금의 기록은 이어받지 않는다 — 엉뚱한 등급이 붙으면 안 된다. */
    @Test
    fun unrelatedCallRecordIsNotInherited() {
        val t = at(18, 0)
        CallLogStore.append(ctx, call("c1", t - 20_000L, "vip", "성수동", "잠실동", 18000))

        val screen = listOf(
            "배정 완료", "배정취소", "메뉴",
            "출발", "역삼동", "도착", "판교",
            "카드 | 확정 | 30,000"
        )
        val parsed = RideParser.parse(screen, CallApp.KAKAO.id, t)!!
        RideTracker.onScreen(ctx, CallApp.KAKAO.id, RideParser.Stage.ASSIGNED, parsed, t, null, null)
        RideTracker.onScreen(ctx, CallApp.KAKAO.id, RideParser.Stage.STARTED, null, t + 5 * 60_000L, null, null)
        RideTracker.onScreen(ctx, CallApp.KAKAO.id, RideParser.Stage.COMPLETED, null, t + 30 * 60_000L, null, null)

        assertEquals("normal", DrivingLogRepository.entries(ctx).single().grade)
    }

    /** 예약콜 목록 화면은 추적 자체가 시작되지 않는다 — 스크린샷의 가짜 줄이 다시 생기지 않는다. */
    @Test
    fun reservedListScreenCreatesNoRide() {
        val t = at(3, 4)
        val screen = listOf(
            "카카오 T 대리", "예약콜 리스트",
            "03:00", "프리미엄", "논현동", "21,200",
            "배정 완료",
            "출발지", "서울 강남구 논현동 100",
            "도착지", "예약콜 리스트",
            "070-1234-5678"
        )
        val stage = RideParser.stageOf(screen)
        assertNull(stage)
        assertNull(RideParser.parse(screen, CallApp.KAKAO.id, t))
        assertEquals(0, DrivingLogRepository.entries(ctx).size)
    }
}
