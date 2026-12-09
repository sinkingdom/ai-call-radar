package com.aicallradar.app

import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.CallType
import com.aicallradar.app.parse.CallParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        assertEquals(CallApp.KAKAO, parsed.app)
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

    // ------------------------------------------------------------------ 티맵 대리

    private fun tmapScreen(vararg extra: String) = listOf(
        "티맵 대리",
        "콜 도착",
        "출발 서울 강남구 역삼동 100",
        "도착 서울 서초구 서초동 200"
    ) + extra

    @Test
    fun tmapPartnerKeywordIsPartnerGrade() {
        val parsed = CallParser.parse(tmapScreen("18,000원", "제휴콜"), CallApp.TMAP)
        assertNotNull(parsed)
        parsed!!
        assertEquals(CallApp.TMAP, parsed.app)
        assertEquals(CallType.PARTNER, parsed.type)
        assertEquals("제휴", parsed.callTypeLabel)
        assertEquals(18000, parsed.fare)
        assertTrue(parsed.badges.contains("제휴"))
        assertFalse(parsed.badges.contains("제휴(070)"))
    }

    @Test
    fun tmapOpenCallKeywordIsAlsoPartnerGrade() {
        val parsed = CallParser.parse(tmapScreen("21,000원", "오픈콜"), CallApp.TMAP)
        assertNotNull(parsed)
        assertEquals(CallType.PARTNER, parsed!!.type)
        assertTrue(parsed.badges.contains("오픈콜"))
    }

    @Test
    fun plainTmapCallIsTmapCallGrade() {
        val parsed = CallParser.parse(tmapScreen("22,000P"), CallApp.TMAP)
        assertNotNull(parsed)
        parsed!!
        assertEquals(CallType.TMAPCALL, parsed.type)
        assertEquals("티맵콜", parsed.callTypeLabel)
        assertEquals(22000, parsed.fare)
        assertEquals("P", parsed.paymentType)
    }

    @Test
    fun tmapScreenWithoutPackageHintIsDetectedFromText() {
        // 설정에 패키지가 빠져 있어도 화면에 '티맵'이 보이면 티맵 규칙으로 읽는다.
        val parsed = CallParser.parse(tmapScreen("19,000원"))
        assertNotNull(parsed)
        parsed!!
        assertEquals(CallApp.TMAP, parsed.app)
        assertEquals(CallType.TMAPCALL, parsed.type)
    }

    // ------------------------------------------------------------- 로지 · 콜마너

    private fun logiScreen(vararg extra: String) = listOf(
        "로지D2",
        "콜 도착",
        "출발 서울 강남구 대치동 10",
        "도착 서울 송파구 잠실동 20"
    ) + extra

    @Test
    fun logiKiloFareMeansTwentyThousandWon() {
        val parsed = CallParser.parse(logiScreen("20K"), CallApp.LOGI)
        assertNotNull(parsed)
        parsed!!
        assertEquals(CallApp.LOGI, parsed.app)
        assertEquals(20000, parsed.fare)
        assertEquals(20000, parsed.netFare)
        assertEquals("P", parsed.paymentType)
        assertEquals(CallType.NORMAL, parsed.type)
        assertEquals("일반", parsed.callTypeLabel)
    }

    @Test
    fun lowerCaseKiloFareIsReadTheSameWay() {
        val parsed = CallParser.parse(logiScreen("35k"), CallApp.LOGI)
        assertNotNull(parsed)
        assertEquals(35000, parsed!!.fare)
    }

    @Test
    fun colmaCorporateCallIsCorpGrade() {
        val screen = listOf(
            "콜마너 기사용",
            "콜 도착",
            "출발 서울 강남구 삼성동 55",
            "도착 서울 강동구 천호동 66",
            "40K",
            "법인콜"
        )
        val parsed = CallParser.parse(screen, CallApp.COLMA)
        assertNotNull(parsed)
        parsed!!
        assertEquals(CallApp.COLMA, parsed.app)
        assertEquals(CallType.CORP, parsed.type)
        assertEquals("법인", parsed.callTypeLabel)
        assertEquals(40000, parsed.fare)
        assertTrue(parsed.badges.contains("법인"))
    }

    @Test
    fun colmaCorporateKiloCallIsDetectedFromTextWithoutPackage() {
        val screen = listOf(
            "콜마너 기사용",
            "콜 도착",
            "출발 서울 강남구 삼성동 55",
            "도착 서울 강동구 천호동 66",
            "25K",
            "법인"
        )
        val parsed = CallParser.parse(screen)
        assertNotNull(parsed)
        parsed!!
        assertEquals(CallApp.COLMA, parsed.app)
        assertEquals(CallType.CORP, parsed.type)
        assertEquals(25000, parsed.fare)
    }

    @Test
    fun logoWonFareStillWorksForLogiCall() {
        val parsed = CallParser.parse(logiScreen("28,000원"), CallApp.LOGI)
        assertNotNull(parsed)
        assertEquals(28000, parsed!!.fare)
        assertEquals(CallType.NORMAL, parsed.type)
    }

    // ------------------------------------------------------- K 표기와 km 구분

    @Test
    fun kilometerDistanceIsNotReadAsFare() {
        // 12km 는 거리다 — 같은 화면의 35,000원을 요금으로 읽어야 한다.
        val parsed = CallParser.parse(logiScreen("거리 12km", "35,000원"), CallApp.LOGI)
        assertNotNull(parsed)
        assertEquals(35000, parsed!!.fare)
    }

    @Test
    fun kilometerDistanceAloneIsNotACall() {
        // 요금 표기가 없고 거리만 있으면 콜로 잡지 않는다.
        assertNull(CallParser.parse(logiScreen("12km"), CallApp.LOGI))
    }

    @Test
    fun kiloFareStopsAtThreeHundred() {
        val ok = CallParser.parse(logiScreen("300K"), CallApp.LOGI)
        assertNotNull(ok)
        assertEquals(300000, ok!!.fare)

        assertNull(CallParser.parse(logiScreen("301K"), CallApp.LOGI))
    }

    @Test
    fun kiloFareInsideLongerTextNeedsBoundary() {
        // 'A35k' 처럼 글자에 붙은 표기는 요금이 아니다.
        assertNull(CallParser.parse(logiScreen("A35k"), CallApp.LOGI))
    }

    // --------------------------------------------------------- 기사 앱 패키지 가리기

    @Test
    fun driverAppPackagesAreRecognised() {
        assertEquals(CallApp.KAKAO, CallApp.ofPackage("com.kakao.taxi.driver"))
        assertEquals(CallApp.TMAP, CallApp.ofPackage("com.tmapmobility.drive.driver"))
        assertEquals(CallApp.LOGI, CallApp.ofPackage("com.logisoft.Logi5"))
        assertEquals(CallApp.COLMA, CallApp.ofPackage("com.callmanerdriver2sharp3"))
    }

    /** 카카오톡·티맵 내비 같은 다른 앱 화면까지 읽지 않는다. */
    @Test
    fun nonDriverAppsAreNotWatched() {
        assertNull(CallApp.ofPackage("com.kakao.talk"))
        assertNull(CallApp.ofPackage("com.skt.tmap.lead"))
        assertNull(CallApp.ofPackage("com.android.chrome"))
    }

    /** 제휴 표시명 — 카카오T 만 070 번호를 곁들인다. */
    @Test
    fun partnerLabelOnlyMentionsThePhoneNumberForKakao() {
        assertEquals("제휴(070)", CallType.PARTNER.labelFor("kakao"))
        assertEquals("제휴", CallType.PARTNER.labelFor("tmap"))
        assertEquals("티맵콜", CallType.TMAPCALL.labelFor("tmap"))
        assertEquals("법인", CallType.CORP.labelFor("colma"))
    }
}
