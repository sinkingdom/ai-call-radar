package com.aicallradar.app

import com.aicallradar.app.data.AppTotal
import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.RideEntry
import com.aicallradar.app.data.RidePayment
import com.aicallradar.app.data.RideRules
import com.aicallradar.app.data.RideTotals
import org.junit.Assert.assertEquals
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
}
