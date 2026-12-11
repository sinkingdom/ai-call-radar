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

    /**
     * 카카오 대리 실제 패키지 (2026-12-10 동생 실기기 IMG_8906~8908 확인).
     * 대리 기사용은 `com.kakao.wheel.driver` 이다.
     */
    @Test
    fun kakaoWheelDriverPackageMapsToKakao() {
        assertEquals(CallApp.KAKAO, CallApp.ofPackage("com.kakao.wheel.driver"))
        // 판올림으로 이름이 늘어나는 경우도 카카오 대리 계열로 본다.
        assertEquals(CallApp.KAKAO, CallApp.ofPackage("com.kakao.wheel.driver.v2"))
        assertEquals(CallApp.KAKAO, CallApp.ofPackage("com.kakao.wheel.passenger"))
    }

    /**
     * 통합 앱 카카오 T 픽커(`com.kakaomobility.flexer`)는 감시하지 않는다 —
     * 퀵·배송 콜이 섞여 대리 콜로 잘못 잡힌다(2026-12-10 사용자 지정: "우선은 대리기사만").
     */
    @Test
    fun kakaoTPickerIsNotWatched() {
        assertNull(CallApp.ofPackage("com.kakaomobility.flexer"))
        assertNull(CallApp.ofPackage("com.kakaomobility.flexer.debug"))
    }

    /** 카카오톡·티맵 내비 같은 다른 앱 화면까지 읽지 않는다. */
    @Test
    fun nonDriverAppsAreNotWatched() {
        assertNull(CallApp.ofPackage("com.kakao.talk"))
        assertNull(CallApp.ofPackage("com.skt.tmap.lead"))
        assertNull(CallApp.ofPackage("com.kakaomobility.kakaonavi"))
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

    // -------------------------------------- 카카오T 실제 화면: 요금 옆 P 가 그림(글자 없음)

    /**
     * IMG_8767 (2026-12-08) — 추천가 콜 팝업.
     * 금액 `41,600` 옆 P 는 노란 원형 이미지라 화면 텍스트에 `원`·`P` 가 없다.
     * 위에 깔린 콜 목록의 `33,600` 이 아니라 팝업의 `41,600` 을 요금으로 읽어야 한다.
     */
    private val kakaoOfferYongsan = listOf(
        "콜 대기", "콜 수요 지도", "리스트 설정",
        "출발지", "도착지", "실제수익",
        "도보 926m(약18분)",
        "출발", "용산동1가 전쟁기념관",
        "도착", "경기 수원 팔달구 우만동 월드메르디앙아파트",
        "약 36분 운행",
        "실제", "수익",
        "카드 | 확정 | 41,600",
        "추천가", "콜발도착",
        "1.0km", "경기 하남시 망월동", "33,600",
        "닫기", "수락"
    )

    @Test
    fun parsesKakaoOfferWhoseFareHasNoWonOrPointText() {
        val parsed = CallParser.parse(kakaoOfferYongsan)
        assertNotNull(parsed)
        parsed!!
        assertEquals(41600, parsed.fare)
        assertEquals(41600, parsed.netFare)
        assertEquals("P", parsed.paymentType)
        assertEquals(CallType.REC, parsed.type)
        assertEquals("용산동1가 전쟁기념관", parsed.origin)
        assertEquals("경기 수원 팔달구 우만동 월드메르디앙아파트", parsed.destination)
    }

    /**
     * IMG_8768 — 귀가지원 콜 팝업. 위 목록의 `16,000 / 현금` 이 비처 잡혀도
     * 팝업(`카드 | 확정 | 18,400`)을 현금으로 읽으면 수수료를 잘못 깎는다.
     */
    private val kakaoOfferSeongsu = listOf(
        "종료", "성동구 성수동2가",
        "5km", "거리순", "오픈콜",
        "541m", "성수동2가", "중량구 신내동 신내동 산중", "16,000", "오픈콜 | 29분", "현금",
        "839m", "성수동1가", "강동구 상일동 고덕센트럴", "20,000", "오픈콜 | 27분", "카드",
        "콜카드 설정", "새로고침",
        "귀가지원 콜", "프로 단독배정",
        "약 15분 운행",
        "출발", "성수동2가 CU 성수에이스타워점",
        "도착", "서울 강남구 대치동 서울 강남구 선릉로82길 41",
        "실제", "수익",
        "카드 | 확정 | 18,400",
        "콜발도착",
        "거절", "1초 뒤 자동수락"
    )

    @Test
    fun parsesHomeSupportOfferAndDoesNotTakeTheListCashRowForPayment() {
        val parsed = CallParser.parse(kakaoOfferSeongsu)
        assertNotNull(parsed)
        parsed!!
        assertEquals(18400, parsed.fare)
        assertEquals(18400, parsed.netFare)
        assertFalse(parsed.isCash)
        assertEquals("P", parsed.paymentType)
        assertEquals(CallType.HOME, parsed.type)
        assertEquals("성수동2가 CU 성수에이스타워점", parsed.origin)
        assertTrue(parsed.destination.contains("선릉로82길"))
    }

    /** 결제 표시가 없는 화면은 쉼표 금액 중 가장 큰 값을 쓰고, 거리·시간은 건너뛴다. */
    @Test
    fun commaAmountFallbackSkipsDistanceAndTimeText() {
        val parsed = CallParser.parse(
            listOf(
                "카카오T 드라이버", "콜 도착",
                "출발 서울 강남구 대치동", "도착 서울 송파구 잠실동",
                "1,024m", "약 22분", "22,500"
            )
        )
        assertNotNull(parsed)
        assertEquals(22500, parsed!!.fare)
    }

    // ------------------------------------- 카카오 T 대리 화면 전환 (2026-12-10 실기기)

    /**
     * `출발` 바로 다음 줄에 `바로 길안내` 버튼, `도착` 다음에 `도착지 확인 중` 상태 문구가 와도
     * 버튼·상태 문구를 주소로 읽지 않는다(v1.0.18 — 알림이 `바로 길안내 → 도착지 확인 중` 으로 나가던 것).
     */
    @Test
    fun wayFindingButtonAndStatusTextAreNotAddresses() {
        val screen = listOf(
            "카카오 T 대리", "콜 도착",
            "내 반경 500m · 중랑구 묵동",
            "출발", "바로 길안내", "묵동", "아름드리치과의원",
            "도착", "도착지 확인 중",
            "실제 수익", "카드 | 확정 | 18,600"
        )
        val parsed = CallParser.parse(screen)
        assertNotNull(parsed)
        parsed!!
        assertFalse("출발지가 버튼 문구면 안 된다: ${parsed.origin}", parsed.origin.contains("길안내"))
        assertFalse("도착지가 상태 문구면 안 된다: ${parsed.destination}", parsed.destination.contains("확인"))
        assertEquals("묵동 아름드리치과의원", parsed.origin)
        assertTrue("도착지가 비어야 한다: ${parsed.destination}", parsed.destination.isBlank())
    }

    // ------------------------------------ v1.0.19: 등급 우선순위 · 노이즈 정리 (IMG_8912)

    /**
     * 사용자가 확정한 카카오T 등급 순서 — **귀가지원 → 프리미엄 → 추천가 → 일반 → 저단가 → 제휴**.
     * 한 화면에 여러 등급 글자가 겹쳐도 위쪽이 이긴다.
     */
    @Test
    fun kakaoGradePriorityFollowsTheOrderTheUserFixed() {
        fun gradeOf(vararg marks: String) =
            CallParser.parse(
                listOf("카카오 T 대리", "콜 도착", "출발 서울 중랑구 묵동 10", "도착 서울 강남구 대치동 20", "18,600") + marks
            )!!.type

        assertEquals(CallType.HOME, gradeOf("귀가지원 콜", "프리미엄", "추천가", "일반", "저단가", "제휴"))
        assertEquals(CallType.VIP, gradeOf("프리미엄", "추천가", "일반", "저단가", "제휴"))
        assertEquals(CallType.REC, gradeOf("추천가", "일반", "저단가", "제휴"))
        assertEquals(CallType.NORMAL, gradeOf("일반", "저단가", "제휴"))
        assertEquals(CallType.LOW, gradeOf("저단가", "제휴"))
        assertEquals(CallType.PARTNER, gradeOf("제휴"))
    }

    /** 제휴(070) 번호와 추천가가 함께 보이면 추천가다 — 제휴가 먼저 잡아먹던 것(2026-12-10 사용자 지시). */
    @Test
    fun recommendedCallWith070NumberIsRecommendedNotPartner() {
        val parsed = CallParser.parse(
            listOf(
                "카카오 T 대리", "콜 도착",
                "출발", "묵동 아름드리치과의원",
                "도착", "서울 강남구 대치동 선릉로82길 41",
                "070-1234-5678", "추천가", "카드 | 확정 | 41,600"
            )
        )
        assertNotNull(parsed)
        parsed!!
        assertEquals(CallType.REC, parsed.type)
        assertEquals("추천가", parsed.callTypeLabel)
    }

    /** `배정취소 가능` 은 배지일 뿐 제휴 콜이 아니다 — 등급 판정에서 뺐다(v1.0.19). */
    @Test
    fun assignCancelBadgeNoLongerMakesItAPartnerCall() {
        val parsed = CallParser.parse(
            listOf(
                "카카오 T 대리", "콜 도착",
                "출발 서울 중랑구 묵동 10", "도착 서울 강남구 대치동 20",
                "배정취소 가능", "카드 | 확정 | 18,600"
            )
        )
        assertNotNull(parsed)
        parsed!!
        assertEquals(CallType.NORMAL, parsed.type)
        assertTrue("배지는 그대로 남는다", parsed.badges.contains("배정취소 가능"))
    }

    /**
     * IMG_8912 19:30:09 — `프로 단독배정 적용중` 배지가 출발지로 읽혀 알림이
     * `프로 단독배정 적용중 → 용인시…` 로 나가던 것. 배지는 배지로만 남기고 주소를 찾는다.
     */
    @Test
    fun soloAssignBadgeIsNotReadAsTheOrigin() {
        val screen = listOf(
            "카카오 T 대리", "콜 도착", "제휴",
            "프로 단독배정 적용중",
            "출발", "용인시수지구 성복동 성동마을엘지빌리지(차)아파트 109동",
            "도착", "서울 중랑구 신내동",
            "카드 | 확정 | 32,000"
        )
        val parsed = CallParser.parse(screen)
        assertNotNull(parsed)
        parsed!!
        assertTrue("출발지가 배지면 안 된다: ${parsed.origin}", parsed.origin.contains("용인시수지구"))
        assertTrue(parsed.badges.contains("프로 단독배정"))
    }

    /** IMG_8912 — 주소 앞 `내위치 :` 접두어를 떼고 동네부터 남긴다. */
    @Test
    fun myLocationPrefixIsStrippedFromTheAddress() {
        val screen = listOf(
            "카카오 T 대리", "콜 도착",
            "내위치 : 서울 중랑구 중화동 50-3 중화역 6호선",
            "도착", "서울 중랑구 묵동 385-6[도림동 187-18]",
            "카드 | 확정 | 35,000"
        )
        val parsed = CallParser.parse(screen)
        assertNotNull(parsed)
        parsed!!
        assertFalse("내위치가 남으면 안 된다: ${parsed.origin}", parsed.origin.contains("내위치"))
        assertTrue(parsed.origin.startsWith("서울 중랑구 중화동"))

        val label = CallParser.parse(
            listOf(
                "카카오 T 대리", "콜 도착",
                "출발", "내 위치: 서울 중랑구 중화동 50-3",
                "도착", "서울 중랑구 묵동",
                "카드 | 확정 | 16,000"
            )
        )
        assertNotNull(label)
        assertFalse("내 위치가 남으면 안 된다: ${label!!.origin}", label.origin.contains("내 위치"))
        assertEquals("서울 중랑구 중화동 50-3", label.origin)
    }

    /**
     * IMG_8912 19:18:54 — 출발지·도착지가 둘 다 없는 반쪽짜리 로딩 화면(`— → —`)은
     * 새 수신 콜로 저장하지 않는다.
     */
    @Test
    fun halfLoadedCardWithNoAddressIsNotACall() {
        val screen = listOf(
            "카카오 T 대리", "콜 도착", "일반",
            "—", "→", "—",
            "카드 | 확정 | 18,600"
        )
        assertNull(CallParser.parse(screen))
    }

    /** 주소가 한쪽만 있어도 콜이다 — 도착지 확인 중이라 출발지만 읽힌 화면을 버리지 않는다. */
    @Test
    fun oneSidedAddressIsStillACall() {
        val parsed = CallParser.parse(
            listOf(
                "카카오 T 대리", "콜 도착", "제휴",
                "출발", "묵동 아름드리치과의원",
                "도착", "도착지 확인 중",
                "카드 | 확정 | 18,600"
            )
        )
        assertNotNull(parsed)
        assertEquals("묵동 아름드리치과의원", parsed!!.origin)
        assertTrue(parsed.destination.isBlank())
    }

    /** `내 반경 500m · 중랑구 묵동` 머리말이 붙은 줄에서 동네만 남긴다. */
    @Test
    fun zoneHeaderIsStrippedFromTheAddress() {
        val screen = listOf(
            "카카오 T 대리", "콜 도착",
            "출발", "내 반경 500m · 중랑구 묵동",
            "도착", "동 수집 대기",
            "카드 | 확정 | 18,600"
        )
        val parsed = CallParser.parse(screen)
        assertNotNull(parsed)
        assertEquals("중랑구 묵동", parsed!!.origin)
        assertTrue("도착지가 상태 문구면 안 된다: ${parsed.destination}", parsed.destination.isBlank())
    }

    // ------------------------------------- 잠은 콜의 진행·종료 화면 (v1.0.20)

    /** `운행종료` 확인 팝업·정산 화면은 이미 잠은 콜 — 새 수신 콜로 읽으면 안 된다. */
    @Test
    fun settlementScreenIsNotANewIncomingCall() {
        val screen = listOf(
            "운행종료", "정산내역",
            "출발", "서울 중랑구 묵동", "도착", "서울 송파구 잠실동",
            "카드 | 확정", "16,000"
        )
        assertNull(CallParser.parse(screen, CallApp.KAKAO))
    }

    /** `도착알림` 을 보낸 화면도 수신 콜이 아니다 — 요금·주소가 그대로 남아 있다. */
    @Test
    fun arrivalNoticeScreenIsNotANewIncomingCall() {
        val screen = listOf(
            "도착알림 완료", "고객에게 도착알림",
            "출발", "서울 중랑구 묵동", "도착", "서울 송파구 잠실동",
            "카드 | 확정", "16,000"
        )
        assertNull(CallParser.parse(screen, CallApp.KAKAO))
    }

    // ------------------------------------ v1.0.24: 콜 카드 운행 시간(etaMin)

    /**
     * 카카오T 콜 카드의 `약 32분 운행` — 10분 이하 삥 · 11~20분 단거리 · 21~39분 중거리 · 40분 이상 장거리.
     * `도보 678m(약13분 )` 같은 도보·픽업 시간은 `운행`이 없어 읽지 않는다.
     */
    @Test
    fun readsRunMinutesOnlyFromTheWordRun() {
        fun etaOf(vararg lines: String) = CallParser.parse(
            listOf(
                "카카오 T 대리", "콜 도착",
                "출발", "서울 강남구 역삼동",
                "도착", "서울 송파구 잠실동",
                "22,000원"
            ) + lines
        )!!.etaMin

        assertEquals(32, etaOf("약 32분 운행"))
        assertEquals(28, etaOf("약 28분 운행"))
        assertEquals(9, etaOf("약 9분 운행"))
        assertEquals(70, etaOf("약 1시간 10분 운행"))
        // IMG_8927 — 도보 시간이 함께 떠도 `운행`이 붙은 87분만 읽는다.
        assertEquals(87, etaOf("도보 678m(약13분 )", "T 전화 | 약 87분 운행", "무료보험"))
        // 운행 시간 표기가 없으면 null — 도보 시간만으로 채우지 않는다.
        assertNull(etaOf("도보 678m(약13분 )"))
    }

    // ------------------------------- v1.0.30: 넘기기·확인 콜 제안 · 콜 대기 화면 (IMG_8957·IMG_8956)

    /**
     * IMG_8957 (2026-12-12) — 단독배정·추천가 콜 제안 팝업.
     * `거절 · 수락` 대신 **`넘기기` · `확인`** 버튼이 뜨고, 카드에는 `출발`·`도착` 라벨 없이
     * `신사동`/`희스토리` → `⌄` → `경기 안산 단원구 성곡동`/`힐스테이트…` 로 찍힌다.
     * 지도 위 현재 위치 머리말(`서울 강남구 신사동 629-34`)을 출발지로 삼으면 안 된다.
     */
    private val kakaoSkipOfferSinsa = listOf(
        "서울 강남구 신사동 629-34",
        "새로고침",
        "넘기기",
        "확인",
        "도보 694m / 약 10분",
        "신사동",
        "희스토리",
        "⌄",
        "경기 안산 단원구 성곡동",
        "힐스테이트시화호라군인테라스오피스텔",
        "약 66분 운행",
        "추천가",
        "카드 | 확정",
        "실제수익",
        "54,400",
        "P"
    )

    @Test
    fun parsesSkipOfferCardWithArrowAndNoLabels() {
        val parsed = CallParser.parse(kakaoSkipOfferSinsa, CallApp.KAKAO)
        assertNotNull(parsed)
        parsed!!
        assertEquals("신사동 희스토리", parsed.origin)
        assertTrue("도착지: ${parsed.destination}", parsed.destination.contains("경기 안산 단원구 성곡동"))
        assertTrue("도착지: ${parsed.destination}", parsed.destination.contains("힐스테이트"))
        assertEquals(54400, parsed.fare)
        assertEquals("P", parsed.paymentType)
        assertEquals(CallType.REC, parsed.type)
        assertEquals(66, parsed.etaMin)
        assertTrue(parsed.badges.contains("추천가"))
    }

    /** 넘기기·확인 버튼이 `출발지`·`도착지`로 읽히지 않는다. */
    @Test
    fun skipAndConfirmButtonsAreNeverAddresses() {
        val parsed = CallParser.parse(kakaoSkipOfferSinsa, CallApp.KAKAO)!!
        assertFalse(parsed.origin.contains("넘기기"))
        assertFalse(parsed.destination.contains("확인"))
        assertFalse(parsed.origin.contains("새로고침"))
        assertFalse(parsed.origin.contains("629-34"))
    }

    /**
     * IMG_8956 (2026-12-12) — 콜 대기 메인 화면.
     * `콜 찾기 종료`·`프로 단독배정 적용중...`·`귀가지원콜`·`강남구 자동수락 중`·`단독배정권`·
     * `선호도착지`·`콜 수요 지도`·`나의 예약`·`콜 리스트` 가 주소·콜로 읽히면 안 된다.
     */
    private val kakaoWaitingScreen = listOf(
        "콜 찾기 종료", "메뉴",
        "서울 송파구 방이동 64 GS25 방이중앙점",
        "프로 단독배정 적용중...",
        "남은시간 39분 24초",
        "귀가지원콜", "강남구 자동수락 중",
        "단독배정권", "적용 중",
        "선호도착지", "14개", "이벤트", "참여가능",
        "콜 수요 지도", "나의 예약", "0건",
        "콜 리스트"
    )

    @Test
    fun waitingScreenIsNotACall() {
        assertNull(CallParser.parse(kakaoWaitingScreen, CallApp.KAKAO))
    }

    /** 대기 화면의 `강남구 자동수락 중` 은 콜 제안이 아니다 — 배정 화면 추적을 막지 않는다(v1.0.30). */
    @Test
    fun waitingScreenIsNotAnOffer() {
        assertFalse(com.aicallradar.app.data.ScreenLabels.looksLikeOffer(kakaoWaitingScreen))
        assertFalse(com.aicallradar.app.data.ScreenLabels.looksLikeStrictOffer(kakaoWaitingScreen))
    }

    /** 넘기기/확인 팝업은 확실한 콜 제안이다 — 뒤에 콜 목록이 비쳐도 그 콜은 잡지 않은 콜이다. */
    @Test
    fun skipOfferIsAStrictOffer() {
        assertTrue(com.aicallradar.app.data.ScreenLabels.looksLikeStrictOffer(kakaoSkipOfferSinsa))
        assertTrue(com.aicallradar.app.data.ScreenLabels.looksLikeOffer(kakaoSkipOfferSinsa))
    }

    /** 사용자 정정(2026-12-11): `T 전화`로 바뀌어 `무료보험`이 붙어도 여전히 제휴 콜이다. */
    @Test
    fun tcallWithFreeInsuranceIsStillPartner() {
        val screen = listOf(
            "카카오 T 대리", "콜 도착",
            "출발", "서울 강남구 역삼동",
            "도착", "서울 송파구 잠실동",
            "T 전화 | 약 87분 운행",
            "무료보험",
            "카드 | 확정 | 68,000"
        )
        val parsed = CallParser.parse(screen)
        assertNotNull(parsed)
        parsed!!
        assertEquals(CallType.PARTNER, parsed.type)
        assertEquals(87, parsed.etaMin)
        assertTrue(parsed.badges.contains("제휴(070)"))
    }
}
