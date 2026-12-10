package com.aicallradar.app

import android.content.Context
import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.CallLogStore
import com.aicallradar.app.data.CallRecord
import com.aicallradar.app.data.DrivingLogRepository
import com.aicallradar.app.data.LogCleanup
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.RideEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.Calendar

/**
 * v1.0.20 — 업데이트 뒤 **기기에 이미 쌓인 중복 줄**을 한 번만 정리한다.
 *
 * 예전 버전이 남긴 파일을 그대로 써 두고(append 경로를 쓰지 않고 파일을 직접 쓴다),
 * 마이그레이션이 한 줄로 합치는지·손으로 넣은 줄은 건드리지 않는지 본다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DuplicateCleanupTest {

    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, hour, minute)
        }.timeInMillis

    @Before
    fun reset() {
        DrivingLogRepository.resetForTest(ctx)
        CallLogStore.resetForTest(ctx)
        LogCleanup.resetForTest(ctx)
        ctx.getSharedPreferences("aicall_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun ride(
        id: String,
        ts: Long,
        origin: String,
        destination: String,
        fare: Int,
        fp: String,
        completedAt: Long = 0L,
        startedAt: Long = 0L,
        auto: Boolean = true
    ) = RideEntry(
        id = id,
        acceptedAt = ts,
        app = CallApp.KAKAO.id,
        origin = origin,
        destination = destination,
        fare = fare,
        fp = fp,
        startedAt = startedAt,
        completedAt = completedAt,
        auto = auto
    )

    private fun writeRides(vararg rows: RideEntry) {
        File(ctx.filesDir, "driving_log.jsonl")
            .writeText(rows.joinToString("") { it.toJson().toString() + "\n" })
        DrivingLogRepository.resetCacheForTest()
    }

    private fun call(
        id: String,
        ts: Long,
        origin: String,
        destination: String,
        fare: Int
    ) = CallRecord(
        id = id,
        receivedAt = ts,
        eventAt = ts,
        pkg = "com.kakao.wheel.driver",
        app = CallApp.KAKAO.id,
        type = "normal",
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

    private fun writeCalls(vararg rows: CallRecord) {
        File(ctx.filesDir, "calls.jsonl")
            .writeText(rows.joinToString("") { it.toJson().toString() + "\n" })
        CallLogStore.resetCacheForTest()
    }

    // ------------------------------------------------------------- 운행일지

    @Test
    fun oldDuplicateRidesAreMergedIntoOne() {
        val t = at(2026, 12, 10, 19, 0)
        writeRides(
            ride("a", t, "묵동", "소망어린이공원", 16000, "fp-a", startedAt = t + 5 * 60_000L,
                completedAt = t + 25 * 60_000L),
            ride("b", t + 90_000L, "서울 중랑구 묵동 먹골역 7번출구", "서울 중랑구 묵동 소망어린이공원", 12800, "fp-b")
        )

        assertEquals(1, DrivingLogRepository.migrateDuplicates(ctx))

        val e = DrivingLogRepository.entries(ctx).single()
        assertEquals("a", e.id)                     // 처음 잡은 줄 그대로
        assertEquals(t, e.acceptedAt)
        assertEquals(16000, e.fare)                 // 총액(큰 쪽) 유지
        assertEquals(t + 25 * 60_000L, e.completedAt)
        assertEquals(t + 5 * 60_000L, e.startedAt)
        // 더 자세히 읽힌 주소를 남긴다.
        assertEquals("서울 중랑구 묵동 먹골역 7번출구", e.origin)
        assertEquals("서울 중랑구 묵동 소망어린이공원", e.destination)
    }

    @Test
    fun manualRidesAreNotTouched() {
        val t = at(2026, 12, 10, 19, 0)
        writeRides(
            ride("hand", t, "묵동", "소망어린이공원", 16000, "fp-hand", auto = false),
            ride("auto", t + 60_000L, "묵동", "소망어린이공원", 16000, "fp-auto")
        )
        assertEquals(0, DrivingLogRepository.migrateDuplicates(ctx))
        assertEquals(2, DrivingLogRepository.entries(ctx).size)
    }

    @Test
    fun differentCallsStaySeparate() {
        val t = at(2026, 12, 10, 19, 0)
        writeRides(
            ride("a", t, "묵동 먹골역", "소망어린이공원", 16000, "fp-a"),
            ride("b", t + 90_000L, "묵동 먹골역", "중랑구청", 16000, "fp-b")
        )
        assertEquals(0, DrivingLogRepository.migrateDuplicates(ctx))
        assertEquals(2, DrivingLogRepository.entries(ctx).size)
    }

    // --------------------------------------------------------------- 수신 콜

    @Test
    fun oldDuplicateCallsAreMergedIntoOne() {
        val t = at(2026, 12, 11, 4, 40)
        writeCalls(
            call("a", t, "역삼동", "포천시", 43200),
            call("b", t + 22_000L, "포천시", "구의제1동", 43200),
            call("c", t + 30 * 60_000L, "역삼동", "포천시", 43200)   // 30분 뒤 같은 요금 — 진짜 다른 콜
        )

        assertEquals(1, CallLogStore.migrateDuplicates(ctx))

        val rows = CallLogStore.recent(ctx)
        assertEquals(2, rows.size)
        val merged = rows.first { it.receivedAt == t }
        assertEquals("a", merged.id)
        assertEquals(43200, merged.fare)
    }

    @Test
    fun callsOutsideTheMinuteStay() {
        val t = at(2026, 12, 11, 4, 40)
        writeCalls(
            call("a", t, "역삼동", "안양동", 28800),
            call("b", t + 2 * 60_000L, "구의제1동", "구의제1동", 28800)
        )
        assertEquals(0, CallLogStore.migrateDuplicates(ctx))
        assertEquals(2, CallLogStore.recent(ctx).size)
    }

    // ------------------------------------------------------------ 한 번만

    @Test
    fun cleanupRunsOnlyOnce() {
        val t = at(2026, 12, 11, 9, 0)
        writeRides(ride("a", t, "묵동", "소망어린이공원", 16000, "fp-a"))
        assertFalse(Prefs.dedupeMigrationDone(ctx))
        LogCleanup.ensureMigrated(ctx)
        assertTrue(Prefs.dedupeMigrationDone(ctx))
        // 다시 불러도 파일을 다시 훑지 않는다(표시가 켜져 있으면 0).
        assertEquals(0, LogCleanup.ensureMigrated(ctx))
    }
}
