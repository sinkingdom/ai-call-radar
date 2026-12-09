package com.aicallradar.app

import com.aicallradar.app.data.AppTotal
import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.RideEntry
import com.aicallradar.app.data.RidePayment
import com.aicallradar.app.data.RideRules
import com.aicallradar.app.data.RideTotals
import com.aicallradar.app.data.ShiftStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 진짜 순수익 계산 — 앱 수수료(P 0% / 현금 20% / 로지·콜마너 20%) + 건당 보험료 + 팁·경유비 - 교통비. */
class RideEntryTest {

    private fun ride(
        fare: Int,
        app: String = CallApp.KAKAO.id,
        payment: String = RidePayment.PREPAID,
        commissionPct: Int? = null,
        insurance: Int = 0,
        tip: Int = 0,
        stopover: Int = 0,
        transit: Int = 0,
        excluded: Boolean = false
    ) = RideEntry(
        id = "t",
        acceptedAt = 0L,
        app = app,
        origin = "역삼",
        destination = "판교",
        fare = fare,
        payment = payment,
        commissionPct = commissionPct ?: RideRules.commissionPct(app, payment),
        insurance = insurance,
        tip = tip,
        stopover = stopover,
        transit = transit,
        excluded = excluded
    )

    @Test
    fun kakaoPrepaidTakesNoCommission() {
        val e = ride(35200)
        assertEquals(0, e.commission)
        assertEquals(35200, e.net)
    }

    @Test
    fun kakaoCashDeductsTwentyPercent() {
        val e = ride(24000, payment = RidePayment.CASH)
        assertEquals(4800, e.commission)
        assertEquals(19200, e.net)
    }

    @Test
    fun tmapPrepaidTakesNoCommission() {
        val e = ride(24000, app = CallApp.TMAP.id)
        assertEquals(0, e.commission)
        assertEquals(24000, e.net)
    }

    @Test
    fun logiAndColmaDeductTwentyPercent() {
        assertEquals(2500, ride(12500, app = CallApp.LOGI.id).commission)
        assertEquals(10000, ride(12500, app = CallApp.LOGI.id).net)
        assertEquals(2000, ride(10000, app = CallApp.COLMA.id).commission)
    }

    @Test
    fun commissionRoundsToNearestWon() {
        assertEquals(2510, ride(12550, payment = RidePayment.CASH).commission)
    }

    @Test
    fun insurancePerRideIsDeducted() {
        val e = ride(35200, insurance = 500)
        assertEquals(34700, e.net)
    }

    @Test
    fun tipAndStopoverAreAddedAndTransitIsDeducted() {
        val e = ride(35200, insurance = 500, tip = 3000, stopover = 2000, transit = 5000)
        assertEquals(34700, e.net)
    }

    @Test
    fun cashWithEverythingCombines() {
        val e = ride(30000, payment = RidePayment.CASH, insurance = 300, tip = 2000, stopover = 1000, transit = 4000)
        // 30,000 - 6,000 - 300 - 4,000 + 2,000 + 1,000
        assertEquals(22700, e.net)
    }

    @Test
    fun excludedRideEarnsNothing() {
        val e = ride(35200, excluded = true)
        assertEquals(0, e.net)
    }

    @Test
    fun totalsSkipExcludedRidesButCountThem() {
        val a = ride(20000)
        val b = ride(10000, payment = RidePayment.CASH)
        val c = ride(30000, excluded = true)
        val totals = RideTotals.of(listOf(a, b, c))
        assertEquals(2, totals.count)
        assertEquals(1, totals.excludedCount)
        assertEquals(30000, totals.fare)
        assertEquals(2000, totals.commission)
        assertEquals(28000, totals.net)
    }

    @Test
    fun appComparisonGroupsByApp() {
        val rows = listOf(
            ride(20000),
            ride(10000),
            ride(15000, app = CallApp.TMAP.id),
            ride(5000, app = CallApp.LOGI.id)
        )
        val totals = AppTotal.of(rows).associateBy { it.app }
        assertEquals(2, totals.getValue(CallApp.KAKAO.id).count)
        assertEquals(30000, totals.getValue(CallApp.KAKAO.id).fare)
        assertEquals(1, totals.getValue(CallApp.TMAP.id).count)
        assertEquals(15000, totals.getValue(CallApp.TMAP.id).net)
        assertEquals(4000, totals.getValue(CallApp.LOGI.id).net)
        assertEquals(0, totals.getValue(CallApp.COLMA.id).count)
    }

    // ------------------------------------------------- 3단계 시간·거리 계산

    @Test
    fun stageTimesBecomeMoveRideAndTotalMinutes() {
        val base = 1_700_000_000_000L
        val e = RideEntry(
            id = "t", acceptedAt = base, app = CallApp.KAKAO.id, origin = "역삼", destination = "판교",
            fare = 30000,
            startedAt = base + 7 * 60_000L,
            completedAt = base + 73 * 60_000L
        )
        assertEquals(7, e.moveMin)
        assertEquals(66, e.rideMin)
        assertEquals(73, e.totalMin)
    }

    @Test
    fun missingStageTimesStayUnknown() {
        val base = 1_700_000_000_000L
        val e = RideEntry(
            id = "t", acceptedAt = base, app = CallApp.KAKAO.id, origin = "역삼", destination = "판교", fare = 30000
        )
        assertNull(e.moveMin)
        assertNull(e.rideMin)
        assertNull(e.totalMin)
    }

    @Test
    fun shiftStatsSumTimeDistanceAndHourly() {
        val noon = 1_700_000_000_000L
        val a = RideEntry(
            id = "a", acceptedAt = noon, app = CallApp.KAKAO.id, origin = "역삼", destination = "판교",
            fare = 30000, startedAt = noon + 7 * 60_000L, completedAt = noon + 73 * 60_000L,
            pickupDistM = 500, rideDistKm = 12.0, idleDistKm = 0.0
        ).copy(waitMin = null)
        val b = RideEntry(
            id = "b", acceptedAt = noon + 120 * 60_000L, app = CallApp.KAKAO.id, origin = "판교", destination = "잠실",
            fare = 20000, startedAt = noon + 130 * 60_000L, completedAt = noon + 160 * 60_000L,
            pickupDistM = 300, rideDistKm = 8.0, idleDistKm = 1.5, waitMin = 47
        )
        val s = ShiftStats.of(listOf(a, b), nowMs = noon + 200 * 60_000L)
        assertEquals(2, s.count)
        assertEquals(50000, s.fare)
        assertEquals(50000, s.net)
        assertEquals(47, s.waitMin)
        assertEquals(160, s.workMin)              // 12:00 → 14:40
        assertEquals(17, s.moveMin)               // 7 + 10
        assertEquals(96, s.rideMin)               // 66 + 30
        assertEquals(113, s.totalMin)
        assertEquals(0.8, s.pickupKm, 0.001)      // 500m + 300m
        assertEquals(20.0, s.rideKm, 0.001)
        assertEquals(1.5, s.idleKm, 0.001)
        assertEquals(18750, s.perHour)            // 50,000 / (160/60)
    }

    @Test
    fun shiftStatsCountsWaitFromPreviousRideWhenMissing() {
        val noon = 1_700_000_000_000L
        val a = RideEntry(
            id = "a", acceptedAt = noon, app = CallApp.KAKAO.id, origin = "역삼", destination = "판교",
            fare = 20000, completedAt = noon + 60 * 60_000L
        )
        val b = RideEntry(
            id = "b", acceptedAt = noon + 100 * 60_000L, app = CallApp.KAKAO.id, origin = "판교", destination = "잠실",
            fare = 20000
        )
        val s = ShiftStats.of(listOf(a, b), nowMs = noon + 100 * 60_000L)
        assertEquals(40, s.waitMin)
    }

    // ------------------------------------------------ 저장 형식 하위 호환
}
