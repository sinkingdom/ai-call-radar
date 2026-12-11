package com.aicallradar.app

import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.CallType
import com.aicallradar.app.data.RideMerge
import com.aicallradar.app.data.ScreenLabels
import com.aicallradar.app.parse.CallGrade
import com.aicallradar.app.parse.CallParser
import com.aicallradar.app.parse.RideParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 콜 등급 여섯 가지와 예약콜 화면 차단 (v1.0.28).
 *
 * 사용자 제보(2026-12-12):
 *  - "이게 아직도 일반 콜이랑 프리미엄 구분을 못 하는 것 같아."
 *  - "일반 콜, 프리미엄 콜, 추천가, 제휴 콜, 이게 다 안 되는 것 같아. 그래도 확인을 좀 해줘, 다시."
 *  - "화면 밑에 보면 예약 콜 있거든? 근데 예약 콜을 눌러보면 그거까지 운행일지 속에 들어가는 것 같아."
 *
 * 그래서 여기서는 ① 카카오T 여섯 등급이 **수신 콜과 운행일지에서 같은 값**으로 나오는지,
 * ② 예약콜 목록 화면이 어느 쪽에도 들어가지 않는지를 실제 화면 글자 순서로 고정한다.
 */
class CallGradeTest {

    /**
     * 카카오 T 대리 배정 완료 화면 — 두 파서가 모두 읽을 수 있는 모양으로 만든 것.
     * 실제 캡처(`IMG_8764`)의 `배정 완료 · 배정취소 · 메뉴 · 주소 · 카드 | 확정` 순서에 등급 배지 한 줄을 더했다.
     */
    private fun assignedScreen(badge: String?): List<String> = listOf(
        "배정 완료", "배정취소", "메뉴"
    ) + listOfNotNull(badge) + listOf(
        "출발", "묵동 먹골역 7번선 7번출구",
        "도착", "서울 중랑구 묵동 소망어린이공원",
        "카드 | 확정 | 16,000"
    )

    // ------------------------------------------------ 카카오T 여섯 등급 · 수신 콜 == 운행일지

    @Test
    fun homeSupportCallIsHomeGradeInBothParsers() {
        assertBoth(CallType.HOME, "귀가지원 콜")
    }

    /** 실제 화면(2026-12-08 `IMG_8768`)의 `귀가지원 콜` · `프로 단독배정` 배지. */
    @Test
    fun homeSupportBadgeWithSoloAssignIsHomeGrade() {
        val screen = assignedScreen(null) + listOf("귀가지원 콜", "프로 단독배정")
        assertEquals(CallType.HOME, CallParser.parse(screen)!!.type)
        assertEquals("home", RideParser.parse(screen, CallApp.KAKAO.id, 0L)!!.grade)
    }

    @Test
    fun premiumCallIsVipGradeInBothParsers() {
        assertBoth(CallType.VIP, "프리미엄")
    }

    /** 실제 화면(2026-12-08 `IMG_8767`)의 `추천가` + `콜발도착` 배지. */
    @Test
    fun recommendedCallIsRecGradeInBothParsers() {
        assertBoth(CallType.REC, "추천가")
    }

    @Test
    fun normalCallIsNormalGradeInBothParsers() {
        assertBoth(CallType.NORMAL, "일반")
    }

    @Test
    fun lowFareCallIsLowGradeInBothParsers() {
        assertBoth(CallType.LOW, "저단가")
        assertBoth(CallType.LOW, "칼질")
    }

    @Test
    fun partnerCallIsPartnerGradeInBothParsers() {
        assertBoth(CallType.PARTNER, "제휴(070)")
        assertBoth(CallType.PARTNER, "제휴")
    }

    /** 배지가 없어도 화면에 070 번호가 찍혀 있으면 제휴 콜이다 — 두 파서가 같이 본다. */
    @Test
    fun phone070WithoutBadgeIsPartnerInBothParsers() {
        assertBoth(CallType.PARTNER, "070-1234-5678")
    }

    /** 사용자 정정(2026-12-11): "티전화도 제휴콜이다." — 수신 콜만 제휴로 잡고 운행일지는 일반이던 것. */
    @Test
    fun tPhoneCallIsPartnerInBothParsers() {
        assertBoth(CallType.PARTNER, "T 전화 배정 완료")
        assertBoth(CallType.PARTNER, "T 전화 | 약 87분 운행")
    }

    /** 배지가 하나도 없는 배정 화면은 그 앱의 기본 등급이다 — 카카오T는 일반. */
    @Test
    fun screenWithoutBadgeIsNormalForKakao() {
        assertBoth(CallType.NORMAL, null as String?)
    }

    /** `CallGrade` 가 화면에 등급 표시가 없다는 것을 알려 준다 — 운행일지가 수신 콜 등급을 이어받는 근거. */
    @Test
    fun gradeFromScreenIsFalseOnlyWhenThereIsNoBadge() {
        val plain = RideParser.parse(assignedScreen(null), CallApp.KAKAO.id, 0L)!!
        assertFalse("배지 없는 배정 화면", plain.gradeFromScreen)
        val premium = RideParser.parse(assignedScreen("프리미엄"), CallApp.KAKAO.id, 0L)!!
        assertTrue(premium.gradeFromScreen)
    }

    // --------------------------------------------- 오분류를 막는 경계

    /** 등급 낱말이 **다른 문장 속에** 있으면 배지가 아니다 — 안내문 한 줄에 등급이 바뀌면 안 된다. */
    @Test
    fun badgeWordInsideASentenceIsNotAGradeBadge() {
        val screen = assignedScreen(null) + listOf("프리미엄 혜택 안내", "일반 콜 안내")
        assertEquals(CallType.NORMAL, CallParser.parse(screen)!!.type)
        assertEquals("normal", RideParser.parse(screen, CallApp.KAKAO.id, 0L)!!.grade)
    }

    /** `배정취소 가능` 은 배지일 뿐 제휴 콜이 아니다(v1.0.19 유지). */
    @Test
    fun assignCancelBadgeIsStillNotPartner() {
        val screen = assignedScreen(null) + listOf("배정취소 가능 잔여 시간 : 48초")
        assertEquals(CallType.NORMAL, CallParser.parse(screen)!!.type)
        assertEquals("normal", RideParser.parse(screen, CallApp.KAKAO.id, 0L)!!.grade)
    }

    /** 로지·콜마너에는 추천가 등급이 없다 — `추천 경로` 같은 글자로 등급을 바꾸지 않는다. */
    @Test
    fun logiRecommendWordIsNotTheRecommendGrade() {
        val screen = listOf(
            "로지D2", "콜 도착",
            "출발 서울 강남구 대치동 10",
            "도착 서울 송파구 잠실동 20",
            "추천 경로", "20K"
        )
        assertEquals(CallType.NORMAL, CallParser.parse(screen, CallApp.LOGI)!!.type)
        assertEquals("normal", CallGrade.of(screen, CallApp.LOGI).id)
        assertEquals(
            "normal",
            RideParser.parse(assignedScreen(null) + "추천 경로", CallApp.LOGI.id, 0L)!!.grade
        )
    }

    @Test
    fun logiCorpCallIsCorpInBothParsers() {
        val screen = assignedScreen(null) + listOf("법인콜")
        assertEquals(CallType.CORP, CallParser.parse(screen, CallApp.LOGI)!!.type)
        assertEquals("corp", RideParser.parse(screen, CallApp.LOGI.id, 0L)!!.grade)
        assertEquals(CallType.CORP, CallParser.parse(screen, CallApp.COLMA)!!.type)
    }

    @Test
    fun tmapPartnerAndPlainCallKeepTheirGrades() {
        val partner = assignedScreen(null) + listOf("오픈콜")
        assertEquals(CallType.PARTNER, CallParser.parse(partner, CallApp.TMAP)!!.type)
        assertEquals("partner", RideParser.parse(partner, CallApp.TMAP.id, 0L)!!.grade)

        val plain = assignedScreen(null)
        assertEquals(CallType.TMAPCALL, CallParser.parse(plain, CallApp.TMAP)!!.type)
        assertEquals("tmapcall", RideParser.parse(plain, CallApp.TMAP.id, 0L)!!.grade)
    }

    /** 카카오T 등급 우선순위 — 사용자가 정한 순서 그대로(귀가지원 → 프리미엄 → 추천가 → 일반 → 저단가 → 제휴). */
    @Test
    fun kakaoBadgePriorityIsUnchanged() {
        val marks = listOf("귀가지원 콜", "프리미엄", "추천가", "일반", "저단가", "제휴(070)")
        assertEquals(CallType.HOME, CallGrade.of(assignedScreen(null) + marks, CallApp.KAKAO))
        assertEquals(CallType.VIP, CallGrade.of(assignedScreen(null) + marks.drop(1), CallApp.KAKAO))
        assertEquals(CallType.REC, CallGrade.of(assignedScreen(null) + marks.drop(2), CallApp.KAKAO))
        assertEquals(CallType.NORMAL, CallGrade.of(assignedScreen(null) + marks.drop(3), CallApp.KAKAO))
        assertEquals(CallType.LOW, CallGrade.of(assignedScreen(null) + marks.drop(4), CallApp.KAKAO))
        assertEquals(CallType.PARTNER, CallGrade.of(assignedScreen(null) + marks.drop(5), CallApp.KAKAO))
    }

    private fun assertBoth(expected: CallType, badge: String?) {
        val screen = assignedScreen(badge)
        val call = CallParser.parse(screen)
        assertNotNull("수신 콜로 읽혀야 한다: $badge", call)
        assertEquals("수신 콜 등급($badge)", expected, call!!.type)
        val ride = RideParser.parse(screen, CallApp.KAKAO.id, 0L)
        assertNotNull("운행일지로 읽혀야 한다: $badge", ride)
        assertEquals("운행일지 등급($badge)", expected.id, ride!!.grade)
    }

    // ---------------------------------------------------- 예약콜 목록 화면 차단

    /**
     * 사용자 스크린샷(2026-12-12 `IMG_8948`)의 가짜 줄을 만든 화면 모양.
     * 예약콜 목록에는 예약된 콜 카드가 `배정 완료`·등급 배지·`070` 번호와 함께 늘어서 있다.
     */
    private val reservedListScreen = listOf(
        "카카오 T 대리", "예약콜 리스트",
        "03:00", "프리미엄", "논현동", "21,200",
        "배정 완료", "상세보기",
        "출발지", "서울 강남구 논현동 100",
        "도착지", "예약콜 리스트",
        "070-1234-5678", "취소"
    )

    @Test
    fun reservedCallListIsNotARide() {
        assertNull(RideParser.parse(reservedListScreen, CallApp.KAKAO.id, 0L))
    }

    @Test
    fun reservedCallListHasNoRideStage() {
        assertNull(RideParser.stageOf(reservedListScreen))
    }

    @Test
    fun reservedCallListIsNotANewIncomingCall() {
        assertTrue(RideParser.isRideLifecycleScreen(reservedListScreen))
        assertNull(CallParser.parse(reservedListScreen, CallApp.KAKAO))
    }

    /** 예약콜 목록 위로 새 콜 제안(수락/거절)이 떠 있으면 그 콜은 진짜 콜이므로 읽어야 한다. */
    @Test
    fun offerOverTheReservedListIsStillRead() {
        val offer = reservedListScreen + listOf(
            "출발", "성수동2가 CU 성수에이스타워점",
            "도착", "서울 강남구 대치동 선릉로82길 41",
            "카드 | 확정 | 18,400",
            "거절", "수락"
        )
        val parsed = CallParser.parse(offer, CallApp.KAKAO)
        assertNotNull(parsed)
        assertEquals(18400, parsed!!.fare)
    }

    /** 예약콜 **상세**(`콜받기` 버튼)는 새 콜 제안도 아니고 운행도 아니다 — 어디에도 넣지 않는다. */
    @Test
    fun reservedCallDetailWithAcceptButtonIsNotACall() {
        val detail = reservedListScreen + listOf("콜받기", "닫기")
        assertNull(CallParser.parse(detail, CallApp.KAKAO))
        assertNull(RideParser.parse(detail, CallApp.KAKAO.id, 0L))
    }

    /**
     * 콜 대기 화면에는 `리스트 설정` 글자와 아래 탭 `예약콜` 이 함께 있다 — 이것을 예약콜 목록으로
     * 오인하면 진짜 콜 카드를 놓친다. 예약콜 **목록** 화면 이름이 있을 때만 막는다.
     */
    @Test
    fun mainCallWaitingScreenIsNotAReservedScreen() {
        val screen = listOf(
            "콜 대기", "콜 수요 지도", "리스트 설정", "콜받기", "예약콜", "내정보",
            "출발", "성수동2가 CU 성수에이스타워점",
            "도착", "서울 강남구 대치동 선릉로82길 41",
            "카드 | 확정 | 18,400", "추천가", "닫기", "수락"
        )
        assertFalse("콜 대기 화면은 예약콜 목록이 아니다", ScreenLabels.isReservedCallScreen(screen))
        val parsed = CallParser.parse(screen, CallApp.KAKAO)
        assertNotNull(parsed)
        assertEquals(CallType.REC, parsed!!.type)
        assertEquals("성수동2가 CU 성수에이스타워점", parsed.origin)
    }

    /** 예약콜 화면 이름과 등급 배지는 주소가 아니다 — 스크린샷의 `프리미엄 → 예약콜 리스트` 재발 방지. */
    @Test
    fun reservedNameAndGradeBadgeAreNeverAddresses() {
        assertTrue(RideMerge.isNoiseAddress("프리미엄"))
        assertTrue(RideMerge.isNoiseAddress("예약콜 리스트"))
        assertTrue(RideMerge.isNoiseAddress("예약콜"))
        assertTrue(RideMerge.isNoiseAddress("제휴(070)"))
        assertFalse(RideMerge.isNoiseAddress("신사동"))
        assertFalse(RideMerge.isNoiseAddress("서울 강남구 논현동 100"))
    }

    /**
     * 예약콜 목록이 아닌 배정 화면에서 등급 배지가 출발지로 읽히면 안 된다
     * (스크린샷의 `프리미엄 → …` 줄이 만들어진 경로).
     */
    @Test
    fun gradeBadgeIsNotReadAsTheOrigin() {
        val screen = listOf(
            "배정 완료", "배정취소", "메뉴", "프리미엄",
            "묵동", "아름드리치과의원", "∨",
            "서울 중랑구 묵동 소망어린이공원",
            "현금 | 확정", "16,000원"
        )
        val ride = RideParser.parse(screen, CallApp.KAKAO.id, 0L)!!
        assertTrue("출발지가 배지면 안 된다: ${ride.origin}", ride.origin != "프리미엄")
        assertEquals("묵동 아름드리치과의원", ride.origin)
        assertEquals(CallType.VIP.id, ride.grade)
    }

    /** 화면 아래 `예약콜` 탭 글자는 주소로 읽히지 않는다. */
    @Test
    fun reservedTabTextIsNotAnAddress() {
        val screen = listOf(
            "배정 완료", "배정취소", "메뉴",
            "묵동", "아름드리치과의원", "∨",
            "서울 중랑구 묵동 소망어린이공원",
            "현금 | 확정", "16,000원",
            "콜받기", "예약콜", "내정보"
        )
        val ride = RideParser.parse(screen, CallApp.KAKAO.id, 0L)!!
        assertEquals("묵동 아름드리치과의원", ride.origin)
        assertEquals("서울 중랑구 묵동 소망어린이공원", ride.destination)
    }
}
