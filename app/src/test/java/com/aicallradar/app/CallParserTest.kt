package com.aicallradar.app

import com.aicallradar.app.data.CallType
import com.aicallradar.app.parse.CallParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallParserTest {

    @Test
    fun parsesRecommendedCallWithBadges() {
        val screen = listOf(
            "카카오T 드라이버",
            "출발",
            "서울 강남구 선릉로 123",
            "도착",
            "서울 송파구 잠실동 45",
            "12,500원",
            "추천가",
            "무료보험"
        )
        val parsed = CallParser.parse(screen)
        assertNotNull(parsed)
        parsed!!
        assertEquals(12500, parsed.fare)
        assertEquals(12500, parsed.netFare)
        assertEquals(CallType.REC, parsed.type)
        assertTrue(parsed.origin.contains("선릉로"))
        assertTrue(parsed.destination.contains("잠실동"))
        assertTrue(parsed.badges.contains("추천가"))
        assertTrue(parsed.badges.contains("무료보험"))
    }

    @Test
    fun cashCallUsesEightyPercentNet() {
        val screen = listOf(
            "콜 도착",
            "출발지: 서울 강남구 역삼동 100",
            "도착지: 서울 서초구 서초동 200",
            "8,000원",
            "현금"
        )
        val parsed = CallParser.parse(screen)
        assertNotNull(parsed)
        parsed!!
        assertEquals(8000, parsed.fare)
        assertEquals(6400, parsed.netFare)
        assertTrue(parsed.isCash)
        assertEquals(CallType.NORMAL, parsed.type)
    }

    @Test
    fun partner070CallIsClassifiedFirst() {
        val screen = listOf(
            "배차 콜",
            "출발 서울 강남구 삼성동",
            "도착 서울 강남구 대치동",
            "070-1234-5678",
            "9,300원"
        )
        val parsed = CallParser.parse(screen)
        assertNotNull(parsed)
        parsed!!
        assertEquals(CallType.PARTNER, parsed.type)
        assertTrue(parsed.badges.contains("제휴(070)"))
    }

    @Test
    fun ignoresScreensWithoutCallSignal() {
        val screen = listOf(
            "카카오T 드라이버",
            "내 정보",
            "이번 주 정산 120,000원"
        )
        assertEquals(null, CallParser.parse(screen))
    }

    @Test
    fun sameCallProducesSameFingerprint() {        val a = CallParser.parse(
            listOf("콜", "출발 서울 강남구 선릉로 1", "도착 서울 송파구 잠실동 2", "11,000원")
        )
        val b = CallParser.parse(
            listOf("콜", "출발 서울 강남구 선릉로 1", "도착 서울 송파구 잠실동 2", "11,000원")
        )
        assertNotNull(a)
        assertNotNull(b)
        assertEquals(a!!.fp, b!!.fp)
    }

    @Test
    fun parsesPaymentTypeAndKoreanCallTypeLabel() {
        val point = CallParser.parse(
            listOf("콜", "출발 서울 강남구 역삼동", "도착 서울 성남시 분당구", "45,000P", "프리미엄")
        )
        assertNotNull(point)
        point!!
        assertEquals(CallType.VIP, point.type)
        assertEquals("P", point.paymentType)
        assertEquals("프리미엄", point.callTypeLabel)

        val cash = CallParser.parse(
            listOf("콜", "출발 서울 강남구 대치동", "도착 서울 성남시 분당구", "38,000원", "현금")
        )
        assertNotNull(cash)
        cash!!
        assertTrue(cash.isCash)
        assertEquals("현금", cash.paymentType)
        assertEquals("일반", cash.callTypeLabel)

        val partner = CallParser.parse(
            listOf("콜", "출발 서울 강남구 삼성동", "도착 서울 강남구 대치동", "070-1234-5678", "9,300원")
        )
        assertNotNull(partner)
        assertEquals("제휴", partner!!.callTypeLabel)
    }
}
