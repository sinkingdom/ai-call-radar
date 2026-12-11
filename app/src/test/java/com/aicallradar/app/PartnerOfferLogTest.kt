package com.aicallradar.app

import android.content.Context
import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.CallType
import com.aicallradar.app.data.DrivingLogRepository
import com.aicallradar.app.data.LogCleanup
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.RideEntry
import com.aicallradar.app.data.RidePayment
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

/**
 * 제휴(070) 콜 제안 화면이 남긴 가짜 운행 정리 (v1.0.30).
 *
 * 사용자 제보(2026-12-12, `IMG_8953`): 동생 폰 운행일지가 24건 · 654,928원인데 실제로 탄 콜은 14건.
 * `#9~#15` 일곱 줄이 모두 `제휴(070)` 이면서 **운행 시간도 이동 시간도 없이**(대기 0~3분) 남아 있었고,
 * 그중 `#12` 는 `4,888원` — 전화번호 `070-4888-…` 의 일부가 요금으로 잘려 들어간 것이었다.
 *
 * 새 버전은 그런 화면을 배정 완료로 읽지 않고([RideParser]·[com.aicallradar.app.data.ScreenLabels]),
 * 이미 쌓인 줄은 업데이트 뒤 한 번 지운다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PartnerOfferLogTest {

    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    private fun at(hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            clear()
            set(2026, 11, 12, hour, minute) // 2026-12-12
        }.timeInMillis

    private fun ride(
        id: String,
        ts: Long,
        fare: Int,
        grade: String,
        origin: String = "청담동",
        destination: String = "하남시 망월동 1062 5-14",
        startedAt: Long = 0L,
        completedAt: Long = 0L,
        auto: Boolean = true,
        excluded: Boolean = false,
        waitMin: Int? = null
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
        startedAt = startedAt,
        completedAt = completedAt,
        auto = auto,
        excluded = excluded,
        waitMin = waitMin,
        grade = grade
    )

    @Before
    fun reset() {
        DrivingLogRepository.resetForTest(ctx)
        LogCleanup.resetForTest(ctx)
        ctx.getSharedPreferences("aicall_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    // ------------------------------------------------- 제휴 0분 운행 = 가짜 줄

    @Test
    fun partnerRowsWithoutAnyRunArePurgedAndRealRidesStay() {
        val t = at(17, 46)
        DrivingLogRepository.appendIfNew(ctx, ride("p9", t, 31280, CallType.PARTNER.id, waitMin = 0))
        DrivingLogRepository.appendIfNew(
            ctx,
            ride(
                "p10", t + 3 * 60_000L, 39040, CallType.PARTNER.id,
                destination = "광주시 태전동 태전그림아파트", waitMin = 3
            )
        )
        DrivingLogRepository.appendIfNew(
            ctx,
            ride(
                "real", t + 60 * 60_000L, 54400, CallType.NORMAL.id,
                origin = "논현동", destination = "현대자동차상가",
                startedAt = t + 60 * 60_000L + 5 * 60_000L,
                completedAt = t + 60 * 60_000L + 55 * 60_000L
            )
        )
        assertEquals(3, DrivingLogRepository.entries(ctx).size)

        val removed = DrivingLogRepository.purgeOfferFakeRows(ctx)

        assertEquals(2, removed)
        val left = DrivingLogRepository.entries(ctx)
        assertEquals(1, left.size)
        assertEquals("real", left.first().id)
    }

    /** 전화번호 일부가 요금으로 잘린 `4,888원` 줄은 등급과 상관없이 지운다. */
    @Test
    fun tinyFareRowIsPurged() {
        DrivingLogRepository.appendIfNew(
            ctx,
            ride("p12", at(17, 58), 4888, CallType.NORMAL.id, origin = "암구정동", destination = "서울 구로구 가리봉동")
        )
        assertEquals(1, DrivingLogRepository.purgeOfferFakeRows(ctx))
        assertEquals(0, DrivingLogRepository.entries(ctx).size)
    }

    /** 실제로 달린 제휴 운행(운행 시작·완료가 남은 줄)은 건드리지 않는다. */
    @Test
    fun partnerRideWithRunTimeIsNeverPurged() {
        val t = at(18, 10)
        DrivingLogRepository.appendIfNew(
            ctx,
            ride(
                "partner-real", t, 35200, CallType.PARTNER.id,
                startedAt = t + 4 * 60_000L, completedAt = t + 34 * 60_000L
            )
        )
        assertEquals(0, DrivingLogRepository.purgeOfferFakeRows(ctx))
        assertEquals(1, DrivingLogRepository.entries(ctx).size)
    }

    // ------------------------------------- 운행 — (한쪽 시각만) 제휴 줄 = 가짜 줄 (v1.0.31)

    /**
     * `운행 —` 로 보이는 제휴(070) 줄 — **완료 시각만** 있고 운행 시작이 없는 줄도 지운다.
     *
     * 사용자 스크린샷(2026-12-12 `IMG_8964`)의 `#9~#14` 6건. v1.0.30 은 `completedAt > 0L` 하나만으로
     * 지키도록 막아서 이 줄들이 그대로 남았다.
     */
    @Test
    fun partnerRowWithOnlyCompletionTimeIsPurged() {
        val t = at(22, 46)
        val row = ride(
            "p9", t, 31280, CallType.PARTNER.id,
            origin = "청담동", destination = "하남시 망월동 1062 5-14",
            completedAt = t + 60_000L, waitMin = 0
        )
        assertEquals(null, row.rideMin) // 화면에는 `운행 —`
        DrivingLogRepository.appendIfNew(ctx, row)

        assertEquals(1, DrivingLogRepository.purgeOfferFakeRows(ctx))
        assertEquals(0, DrivingLogRepository.entries(ctx).size)
    }

    /** 운행 **시작 시각만** 있고 완료가 없는 제휴(070) 줄도 지운다. */
    @Test
    fun partnerRowWithOnlyStartTimeIsPurged() {
        val t = at(23, 5)
        DrivingLogRepository.appendIfNew(
            ctx,
            ride(
                "p13", t, 35000, CallType.PARTNER.id,
                origin = "신사동", destination = "서초 청담로 139-1",
                startedAt = t + 60_000L, waitMin = 1
            )
        )

        assertEquals(1, DrivingLogRepository.purgeOfferFakeRows(ctx))
        assertEquals(0, DrivingLogRepository.entries(ctx).size)
    }

    /** 완료가 시작보다 앞선(0분) 제휴 줄도 `운행 —` 이므로 지운다. */
    @Test
    fun partnerRowWithZeroMinuteRunIsPurged() {
        val t = at(23, 20)
        DrivingLogRepository.appendIfNew(
            ctx,
            ride(
                "p14", t, 32640, CallType.PARTNER.id,
                startedAt = t + 5 * 60_000L, completedAt = t + 4 * 60_000L
            )
        )

        assertEquals(1, DrivingLogRepository.purgeOfferFakeRows(ctx))
        assertEquals(0, DrivingLogRepository.entries(ctx).size)
    }

    /** 1분이라도 실제로 달린 제휴 운행은 `운행 1분` 으로 남으므로 지키다. */
    @Test
    fun partnerRideOfOneMinuteIsKept() {
        val t = at(23, 25)
        val row = ride(
            "partner-1min", t, 31280, CallType.PARTNER.id,
            startedAt = t + 2 * 60_000L, completedAt = t + 3 * 60_000L
        )
        assertEquals(1, row.durationMin())
        DrivingLogRepository.appendIfNew(ctx, row)

        assertEquals(0, DrivingLogRepository.purgeOfferFakeRows(ctx))
        assertEquals(1, DrivingLogRepository.entries(ctx).size)
    }

    /** 손으로 넣은 줄·제외 표시한 줄은 사용자의 기록이므로 지우지 않는다. */
    @Test
    fun manualAndExcludedRowsAreNeverPurged() {
        val t = at(17, 20)
        DrivingLogRepository.appendIfNew(
            ctx, ride("manual", t, 33400, CallType.PARTNER.id, auto = false)
        )
        DrivingLogRepository.appendIfNew(
            ctx, ride("excluded", t + 60_000L, 35000, CallType.PARTNER.id, excluded = true)
        )
        assertEquals(0, DrivingLogRepository.purgeOfferFakeRows(ctx))
        assertEquals(2, DrivingLogRepository.entries(ctx).size)
    }

    /** 배정 후 이동 거리가 잡힌 줄(운행 추적이 실제로 돈 줄)은 남긴다. */
    @Test
    fun rowWithTrackedDistanceStays() {
        val t = at(17, 30)
        DrivingLogRepository.appendIfNew(
            ctx,
            ride("tracked", t, 32640, CallType.PARTNER.id).copy(pickupDistM = 940)
        )
        assertEquals(0, DrivingLogRepository.purgeOfferFakeRows(ctx))
    }

    // ------------------------------------------------------------ 판당 한 번

    /** 업데이트 뒤 정리는 판당 한 번만 돈다 — 다음 실행에서 새 기록까지 지우지 않는다. */
    @Test
    fun cleanupRunsOnceAndRemembers() {
        DrivingLogRepository.appendIfNew(ctx, ride("p9", at(17, 46), 31280, CallType.PARTNER.id))
        assertFalse(Prefs.dedupeMigrationDoneV30(ctx))
        assertTrue(LogCleanup.ensureMigrated(ctx) > 0)
        assertTrue(Prefs.dedupeMigrationDoneV30(ctx))
        assertEquals(0, DrivingLogRepository.entries(ctx).size)

        // 정리 뒤에 생긴 줄은 다음 실행에서 건드리지 않는다(이 버전은 그런 줄을 만들지 않지만,
        // 표시가 실제로 서는지 확인한다).
        DrivingLogRepository.appendIfNew(ctx, ride("p10", at(17, 49), 39040, CallType.PARTNER.id))
        assertEquals(0, LogCleanup.ensureMigrated(ctx))
        assertEquals(1, DrivingLogRepository.entries(ctx).size)
    }

    /**
     * `v1.0.30` 을 이미 깐 기기(V30 표시 켜짐)에서도 `v1.0.31` 정리가 **한 번 더** 돈다.
     *
     * 동생 폰이 바로 그 상태였다 — v1.0.30 이 `4,888원` 1건만 지우고 표시를 올려서,
     * `#9~#14` 6건은 다시 손대지 못했다.
     */
    @Test
    fun v31CleanupRunsAgainOnV30Device() {
        Prefs.setDedupeMigrationDoneV30(ctx) // v1.0.30 을 이미 한 번 연 기기
        val t = at(22, 46)
        DrivingLogRepository.appendIfNew(
            ctx,
            ride(
                "p9", t, 31280, CallType.PARTNER.id,
                origin = "청담동", destination = "하남시 망월동 1062 5-14",
                completedAt = t + 60_000L, waitMin = 0
            )
        )
        assertFalse(Prefs.dedupeMigrationDoneV31(ctx))

        assertTrue(LogCleanup.ensureMigrated(ctx) > 0)

        assertTrue(Prefs.dedupeMigrationDoneV31(ctx))
        assertEquals(0, DrivingLogRepository.entries(ctx).size)
    }
}
