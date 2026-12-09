package com.aicallradar.app

import com.aicallradar.app.data.CallRecord
import com.aicallradar.app.data.CallSummary
import com.aicallradar.app.data.CallWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 수신 콜 탭 시간 필터 — 5분 · 10분 · 30분 · 전체.
 * 고른 구간만 목록에 남고, 상단 요약도 그 구간 건수를 먼저 보여 준다.
 */
class CallWindowTest {

    private val now = 1_800_000_000_000L

    private fun call(at: Long) = CallRecord(
        id = "call-$at",
        receivedAt = at,
        eventAt = at,
        pkg = "com.kakao.taxi.driver",
        app = "kakao",
        type = "normal",
        origin = "역삼역",
        destination = "강남역",
        fare = 13000,
        isCash = true,
        netFare = 10400,
        badges = emptyList(),
        fp = "fp-$at",
        zoneId = "yeoksam",
        raw = ""
    )

    @Test
    fun fiveMinuteWindowKeepsOnlyTheLastFiveMinutes() {
        val records = listOf(
            call(now - 2 * 60_000L),
            call(now - 5 * 60_000L),
            call(now - 6 * 60_000L),
            call(now - 40 * 60_000L)
        )
        val kept = CallWindow.FIVE.within(records, now)
        assertEquals(2, kept.size) // 2분 전 + 꼭 5분 전까지
    }

    @Test
    fun thirtyMinuteWindowDropsOlderCalls() {
        val records = listOf(call(now - 10 * 60_000L), call(now - 31 * 60_000L))
        assertEquals(1, CallWindow.THIRTY.within(records, now).size)
    }

    @Test
    fun allWindowKeepsEverything() {
        val records = listOf(call(now - 2 * 60_000L), call(now - 3 * 24 * 60 * 60_000L))
        assertEquals(2, CallWindow.ALL.within(records, now).size)
    }

    @Test
    fun filterOrderAndDefault() {
        assertEquals(listOf("5분", "10분", "30분", "전체"), CallWindow.values().map { it.label })
        assertEquals(CallWindow.ALL, CallWindow.DEFAULT)
        assertEquals(CallWindow.THIRTY, CallWindow.of("30"))
        assertEquals(CallWindow.ALL, CallWindow.of("모르는값"))
    }

    @Test
    fun summaryLeadsWithTheSelectedWindow() {
        assertEquals(
            "최근 5분 1건 · 이번 근무일 12건 · 전체 40건",
            CallSummary.line(all = 40, shown = 1, window = CallWindow.FIVE, today = 12)
        )
        assertEquals(
            "전체 40건 · 이번 근무일 12건",
            CallSummary.line(all = 40, shown = 40, window = CallWindow.ALL, today = 12)
        )
    }

    @Test
    fun emptyHintSeparatesNoRecordsFromNoRecordsInThisWindow() {
        assertTrue(CallSummary.emptyHint(0, CallWindow.ALL).contains("아직 수신 콜 기록이 없습니다"))
        val filtered = CallSummary.emptyHint(7, CallWindow.TEN)
        assertTrue(filtered, filtered.contains("최근 10분 동안"))
        assertTrue(filtered, filtered.contains("지난 콜 7건"))
    }
}
