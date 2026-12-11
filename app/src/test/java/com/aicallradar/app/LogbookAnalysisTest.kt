package com.aicallradar.app

import com.aicallradar.app.data.AiBadge
import com.aicallradar.app.data.CallType
import com.aicallradar.app.data.LogbookAnalysis
import com.aicallradar.app.data.RideBand
import com.aicallradar.app.data.RideEntry
import com.aicallradar.app.data.RidePayment
import com.aicallradar.app.data.RunStyle
import com.aicallradar.app.data.ShiftClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * 운행일지 AI 분석 — 웹(v1.0.13~)의 표·AI 분석 규칙을 네이티브로 옮긴 계산부의 단위 테스트.
 * 기기·서버 없이 돈다: 기기 안 기록만으로 계산하는지(토큰·크레딧 0원)와 규칙이 고정됐는지를 본다.
 */
class LogbookAnalysisTest {

    private fun at(day: Int, hour: Int, minute: Int = 0): Long =
        Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    /** 콜 한 건 — 배정 · 운행 시작 · 완료 시각과 거리를 함께 넣는다. */
    private fun ride(
        id: String,
        assign: Long,
        startMin: Int = 5,
        runMin: Int = 20,
        origin: String = "역삼동",
        dest: String = "삼성동",
        fare: Int = 18000,
        pickupM: Int? = 500,
        rideKm: Double? = 5.0,
        wait: Int? = null,
        grade: String = "",
        app: String = "kakao",
        payment: String = RidePayment.PREPAID
    ): RideEntry = RideEntry(
        id = id,
        acceptedAt = assign,
        app = app,
        origin = origin,
        destination = dest,
        fare = fare,
        payment = payment,
        commissionPct = if (payment == RidePayment.CASH) 20 else 0,
        startedAt = assign + startMin * 60_000L,
        completedAt = assign + (startMin + runMin) * 60_000L,
        pickupDistM = pickupM,
        rideDistKm = rideKm,
        waitMin = wait,
        grade = grade
    )

    // ------------------------------------------------------------- 기본 규칙

    @Test
    fun waitIsMeasuredFromPreviousRideEndToNextAssignment() {
        // 1번 콜 운행 완료 19:25 → 2번 콜 배정 19:47 = 22분 대기 (저장값 없이 계산)
        val first = ride("r1", at(10, 19, 0), startMin = 5, runMin = 20)
        val second = ride("r2", at(10, 19, 47), startMin = 4, runMin = 18)
        val waits = LogbookAnalysis.waitsOf(listOf(first, second))
        assertNull("첫 콜은 앞 콜이 없어 대기 없음", waits[0])
        assertEquals(22, waits[1])
    }

    @Test
    fun storedWaitWinsOverCalculatedGap() {
        val first = ride("r1", at(10, 19, 0), runMin = 20)
        val second = ride("r2", at(10, 19, 47), wait = 7)
        assertEquals(7, LogbookAnalysis.waitsOf(listOf(first, second))[1])
    }

    @Test
    fun bandsFollowRunMinutesOnly() {
        assertEquals(RideBand.BBANG, LogbookAnalysis.bandOf(ride("a", at(10, 19, 0), runMin = 10)))
        assertEquals(RideBand.SHORT, LogbookAnalysis.bandOf(ride("b", at(10, 19, 0), runMin = 15)))
        assertEquals(RideBand.MID, LogbookAnalysis.bandOf(ride("c", at(10, 19, 0), runMin = 30)))
        assertEquals(RideBand.LONG, LogbookAnalysis.bandOf(ride("d", at(10, 19, 0), runMin = 45)))
        // 경계값: 10분 이하 삥 · 11~20분 단거리 · 21~39분 중거리 · 40분 이상 장거리
        assertEquals(RideBand.SHORT, LogbookAnalysis.bandOf(ride("e", at(10, 19, 0), runMin = 20)))
        assertEquals(RideBand.MID, LogbookAnalysis.bandOf(ride("f", at(10, 19, 0), runMin = 21)))
        assertEquals(RideBand.MID, LogbookAnalysis.bandOf(ride("g", at(10, 19, 0), runMin = 39)))
        assertEquals(RideBand.LONG, LogbookAnalysis.bandOf(ride("h", at(10, 19, 0), runMin = 40)))
        // 시간이 없으면 요금·거리로 짐작하지 않고 분류에서 뺀다
        val noTime = RideEntry(id = "i", acceptedAt = at(10, 19, 0), app = "kakao", origin = "역삼동",
            destination = "판교", fare = 30000, rideDistKm = 20.0)
        assertNull("시간 없는 콜은 금액·거리로 분류하지 않는다", LogbookAnalysis.bandOf(noTime))
    }

    /** 콜 카드의 `약 N분 운행` 도 같은 네 구간으로 나눈다 — 수신 콜 필터가 이 함수를 쓴다. */
    @Test
    fun etaMinutesUseTheSameFourBands() {
        assertEquals(RideBand.BBANG, RideBand.ofMinutes(9))
        assertEquals(RideBand.BBANG, RideBand.ofMinutes(10))
        assertEquals(RideBand.SHORT, RideBand.ofMinutes(11))
        assertEquals(RideBand.SHORT, RideBand.ofMinutes(20))
        assertEquals(RideBand.MID, RideBand.ofMinutes(21))
        assertEquals(RideBand.MID, RideBand.ofMinutes(32))
        assertEquals(RideBand.MID, RideBand.ofMinutes(39))
        assertEquals(RideBand.LONG, RideBand.ofMinutes(40))
        assertEquals(RideBand.LONG, RideBand.ofMinutes(87))
        assertNull(RideBand.ofMinutes(null))
        assertNull(RideBand.ofMinutes(0))
    }

    /** 사용자 확정(2026-12-11): 10분 이하 콜은 3만원짜리여도 무조건 삥 — 금액은 기준이 아니다. */
    @Test
    fun tenMinuteThirtyThousandWonCallIsBbang() {
        val pricey = ride("p", at(10, 19, 0), runMin = 10, fare = 30000, rideKm = 9.0)
        assertEquals(RideBand.BBANG, LogbookAnalysis.bandOf(pricey))
        val an = LogbookAnalysis.analyze(listOf(pricey), RunStyle.BBANG)
        assertEquals(1, an.styleCount)
        assertEquals(AiBadge.PLAIN, an.rows[0].badge?.kind)
        assertEquals("⚡ 삥", an.rows[0].badge?.label)
        assertTrue(an.rows[0].coach.contains("운행 10분"))
    }

    @Test
    fun sameDongRotationIsRecognised() {
        val rot = ride("r", at(10, 19, 0), origin = "청담동", dest = "청담동")
        assertEquals("청담동", LogbookAnalysis.sameDongOf(rot))
        assertTrue(LogbookAnalysis.isQuickBbang(rot))

        val other = ride("o", at(10, 19, 0), origin = "역삼동", dest = "판교")
        assertEquals("", LogbookAnalysis.sameDongOf(other))
        assertFalse(LogbookAnalysis.isQuickBbang(other))
    }

    // ---------------------------------------------------------------- 분석

    @Test
    fun emptyDayReturnsNoRowsAndNoStrategy() {
        val an = LogbookAnalysis.analyze(emptyList(), RunStyle.MIX)
        assertEquals(0, an.dayCount)
        assertTrue(an.rows.isEmpty())
        assertTrue(an.strategy.isEmpty())
        val rows = LogbookAnalysis.summaryRows(an, "12/10 (목)")
        assertEquals(1, rows.size)
        assertEquals("기록 없음", rows[0].key)
    }

    @Test
    fun styleChipKeepsOnlyThatBandsCallsAndMarksTheRest() {
        val bbang = ride("b1", at(10, 19, 0), runMin = 5, fare = 9000, origin = "청담동", dest = "청담동")
        val long = ride("l1", at(10, 19, 30), runMin = 55, fare = 42000, rideKm = 30.0)

        val bbangAn = LogbookAnalysis.analyze(listOf(bbang, long), RunStyle.BBANG)
        assertEquals(2, bbangAn.dayCount)
        assertEquals(1, bbangAn.styleCount)
        assertEquals(AiBadge.QUICK, bbangAn.rows[0].badge?.kind)
        assertEquals(AiBadge.OUT, bbangAn.rows[1].badge?.kind)
        assertTrue(bbangAn.rows[1].advice.contains("스타일을 바꾸면"))

        val longAn = LogbookAnalysis.analyze(listOf(bbang, long), RunStyle.LONG)
        assertEquals(1, longAn.styleCount)
        assertEquals(AiBadge.OUT, longAn.rows[0].badge?.kind)
        assertEquals("💎 고단가", longAn.rows[1].badge?.label)
    }

    @Test
    fun mixStyleUsesEveryCallAndFindsBestTimeBandAndDong() {
        val a = ride("a", at(10, 19, 0), runMin = 20, fare = 20000, origin = "역삼동", dest = "삼성동")
        val b = ride("b", at(10, 19, 40), runMin = 25, fare = 26000, origin = "역삼동", dest = "잠실동")
        val c = ride("c", at(10, 22, 10), runMin = 30, fare = 15000, origin = "판교동", dest = "서현동")

        val an = LogbookAnalysis.analyze(listOf(a, b, c), RunStyle.MIX)
        assertEquals(3, an.dayCount)
        assertEquals(3, an.styleCount)
        assertTrue(an.bands.any { it.label == "18~20시" })
        assertNotNull(an.dongs.firstOrNull { it.dong == "역삼동" })
        assertEquals(2, an.dongs.first { it.dong == "역삼동" }.count)
        assertTrue(an.strategy.isNotEmpty())
        assertTrue("표본 5건 미만이면 정밀 분석 전 안내: ${an.warn}", an.warn.contains("3건"))
    }

    @Test
    fun eachCallGetsOneSentenceAdviceNotANumberDump() {
        val r = ride("a", at(10, 19, 0), runMin = 20, fare = 20000)
        val an = LogbookAnalysis.analyze(listOf(r), RunStyle.MIX)
        val advice = LogbookAnalysis.plain(an.rows[0].advice)
        assertTrue("조언은 문장으로 끝난다: $advice", advice.trim().endsWith("."))
        assertTrue("숫자만 늘어놓지 않는다: $advice", advice.split(" · ").size <= 2)
        assertFalse("화살표·괄호 나열 없이 문장으로: $advice", advice.contains("→"))
    }

    @Test
    fun waitingRideIsCalledOutAsGap() {
        val first = ride("a", at(10, 19, 0), startMin = 5, runMin = 10)
        val second = ride("b", at(10, 19, 45), startMin = 5, runMin = 10)
        val an = LogbookAnalysis.analyze(listOf(first, second), RunStyle.BBANG)
        // 첫 콜은 운영 시작 19:05, 완료 19:15 → 2번 콜 배정 19:45 = 30분 공백
        assertEquals(30, LogbookAnalysis.waitsOf(listOf(first, second))[1])
        val secondRow = an.rows[1]
        assertEquals(AiBadge.WAIT, secondRow.badge?.kind)
        assertTrue(secondRow.advice.contains("30분"))
    }

    @Test
    fun excludedRideStaysInTableButOutOfTotals() {
        val ok = ride("a", at(10, 19, 0), fare = 20000)
        val dropped = ride("b", at(10, 20, 0), fare = 30000).copy(excluded = true)
        val an = LogbookAnalysis.analyze(listOf(ok, dropped), RunStyle.MIX)
        assertEquals(1, an.dayCount)
        assertEquals(1, an.stats.count)
        assertEquals(20000, an.stats.net)
        assertTrue(an.rows[1].advice.contains("뺀 콜"))
    }

    @Test
    fun moneyUnitFollowsTheCallApp() {
        val kakao = ride("k", at(10, 19, 0), fare = 9000)
        assertEquals("9,000P", com.aicallradar.app.data.Money.text(kakao.app, kakao.net, false))
        val cash = ride("c", at(10, 20, 0), fare = 10000, payment = RidePayment.CASH)
        // 카카오T 현금 20% 수수료 → 순수익 8,000원
        assertEquals(8000, cash.net)
        assertEquals("8,000원", com.aicallradar.app.data.Money.text(cash.app, cash.net, true))
    }

    @Test
    fun gradeAndAppAreCountedInTheEfficiencyTable() {
        val normal = ride("n", at(10, 19, 0), fare = 20000, grade = CallType.NORMAL.id)
        val vip = ride("v", at(10, 20, 0), fare = 40000, grade = CallType.VIP.id)
        val an = LogbookAnalysis.analyze(listOf(normal, vip), RunStyle.MIX)
        assertEquals(2, an.grades.size)
        assertTrue(an.grades.all { it.appLabel() == "카카오T" })
        assertTrue(an.grades.any { it.gradeLabel() == "프리미엄" })
    }

    // ------------------------------------------------------ 종합 분석표 · 비교

    @Test
    fun summaryTableHasTheFiveRowsWithDividedCells() {
        val rides = (0..5).map { i ->
            ride("r$i", at(10, 19, i * 8), runMin = 20, fare = 20000, origin = if (i < 4) "역삼동" else "판교동")
        }
        val an = LogbookAnalysis.analyze(rides, RunStyle.MIX)
        val rows = LogbookAnalysis.summaryRows(an, "12/10 (목)")
        assertEquals(listOf("① 핵심 지표", "② 잘된 구간", "공백 원인", "③ 오늘 총평", "다음 전략"), rows.map { it.key })
        assertTrue(rows[0].body.contains("시간당"))
        assertTrue(rows[3].body.contains("순수익"))
    }

    @Test
    fun summaryTableSaysWhenStyleHasNoCall() {
        val long = ride("l", at(10, 19, 0), runMin = 55, fare = 42000, rideKm = 30.0)
        val an = LogbookAnalysis.analyze(listOf(long), RunStyle.BBANG)
        val rows = LogbookAnalysis.summaryRows(an, "12/10 (목)")
        assertEquals(1, rows.size)
        assertEquals("기준 밖", rows[0].key)
    }

    @Test
    fun previousShiftCompareCountsOnlyUpToTheSameTime() {
        val todayView = ShiftClock.shiftDate(at(10, 21, 0))
        val yesterday = ShiftClock.addDays(todayView, -1)
        val yesterdayStart = ShiftClock.shiftStartMs(yesterday)
        val early = ride("y1", yesterdayStart + 60 * 60_000L, fare = 20000)   // 어제 09:00
        val late = ride("y2", yesterdayStart + 6 * 60 * 60_000L, fare = 50000) // 어제 14:00 (아직 안 지난 시각)
        val nowMs = ShiftClock.shiftStartMs(todayView) + 3 * 60 * 60_000L + 60_000L  // 오늘 11:01
        val vs = LogbookAnalysis.compareToPrevious(listOf(early, late), todayView, 20000, nowMs)
        // 어제 09:00 콜만 '같은 시각' 안에 든다 (14:00 은 아직)
        assertEquals(20000, vs.previousNet)
        assertEquals(0, vs.diff)
        assertNotNull(vs.previousShift)
    }

    @Test
    fun josaPicksTheRightParticle() {
        assertEquals("으로", LogbookAnalysis.josaRo("삼성동"))
        assertEquals("로", LogbookAnalysis.josaRo("신사"))
        assertEquals("로", LogbookAnalysis.josaRo(""))
    }

    @Test
    fun weekdayLabelUsesKoreanDayNames() {
        // 2026-12-10 은 목요일
        assertEquals("12/10 (목)", labelOf("2026-12-10"))
    }

    /** 패널과 같은 규칙의 근무일 머리표 — 분석 결과가 날짜별로 섞이지 않는지 함께 고정한다. */
    private fun labelOf(dateKey: String): String {
        val f = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.KOREA)
        val d = f.parse(dateKey)!!
        val md = java.text.SimpleDateFormat("MM/dd", java.util.Locale.KOREA).format(d)
        val dow = arrayOf("일", "월", "화", "수", "목", "금", "토")[
            Calendar.getInstance().apply { time = d }.get(Calendar.DAY_OF_WEEK) - 1
        ]
        return "$md ($dow)"
    }
}
