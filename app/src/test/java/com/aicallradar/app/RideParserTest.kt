package com.aicallradar.app

import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.RidePayment
import com.aicallradar.app.parse.RideParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 배정 완료(수락된) 화면 자동 기록 — 실제 카카오T 화면 캡처(2026-12-08)의 텍스트 순서로 검증한다.
 * 콜 제안(수락/거절) 화면은 아직 잡지 않은 콜이므로 일지에 넣지 않는다.
 */
class RideParserTest {

    /** IMG_8764 — 삼평동 GS25 → 서초동 마제스타시티, 카드|확정 35,200P */
    private val assignedKakao = listOf(
        "배정 완료", "배정취소", "메뉴",
        "삼평동", "GS25 판교에미지점", "∨",
        "서울 서초구 서초동", "마제스타시티힐스테이트서리풀아파트",
        "카드 | 확정", "35,200", "P",
        "고객", "운영센터", "고객과 만날 장소 길찾기",
        "고객에게 위치정보가 공유됩니다.", "밀어서 고객에게 도착알림"
    )

    /** IMG_8765 — T 전화 배정 완료, 무료보험, 카드|확정 24,000P */
    private val assignedTPhone = listOf(
        "배정취소", "T 전화 배정 완료", "메뉴",
        "배정취소 가능 잔여 시간 : 48초",
        "성남시분당구 삼평동 672-4", "∨", "용인시수지구 풍덕천동 동부아파트",
        "무료보험", "카드 | 확정", "24,000", "P",
        "고객", "상황실", "메모", "고객과 만날 장소 길찾기",
        "출발지에 도착하시면 도착완료 해주세요.", "밀어서 고객에게 도착완료"
    )

    /** IMG_8700 — 배정 완료, 청계동 동탄역 → 강남구 개포동, 35,200P */
    private val assignedTongtan = listOf(
        "배정취소", "배정 완료", "메뉴",
        "청계동", "동탄역 그랜비아스타", "∨",
        "서울 강남구 개포동", "서울 강남구 개포로 264",
        "카드 | 확정", "35,200", "P",
        "고객과 통화", "고객과 메시지", "고객과 만날 장소 길찾기"
    )

    @Test
    fun parsesAssignedScreenIntoARide() {
        val ride = RideParser.parse(assignedKakao, CallApp.KAKAO.id, 0L)
        assertNotNull(ride)
        ride!!
        assertEquals(35200, ride.fare)
        assertEquals(RidePayment.PREPAID, ride.payment)
        assertEquals(0, ride.commissionPct)
        assertEquals("삼평동 GS25 판교에미지점", ride.origin)
        assertEquals("서울 서초구 서초동 마제스타시티힐스테이트서리풀아파트", ride.destination)
    }

    @Test
    fun keepsFreeInsuranceBadgeAndSkipsCountdownText() {
        val ride = RideParser.parse(assignedTPhone, CallApp.KAKAO.id, 0L)!!
        assertEquals(24000, ride.fare)
        assertEquals("성남시분당구 삼평동 672-4", ride.origin)
        assertEquals("용인시수지구 풍덕천동 동부아파트", ride.destination)
        assertTrue(ride.badges.contains("무료보험"))
    }

    @Test
    fun parsesTongtanToGaepo() {
        val ride = RideParser.parse(assignedTongtan, CallApp.KAKAO.id, 0L)!!
        assertEquals(35200, ride.fare)
        assertEquals("청계동 동탄역 그랜비아스타", ride.origin)
        assertEquals("서울 강남구 개포동 서울 강남구 개포로 264", ride.destination)
    }

    @Test
    fun cashRideGetsTwentyPercentCommission() {
        val screen = listOf(
            "배정 완료", "배정취소", "메뉴",
            "역삼동", "테헤란로 123", "∨",
            "잠실동", "잠실주공5단지",
            "현금", "12,500원", "고객"
        )
        val ride = RideParser.parse(screen, CallApp.KAKAO.id, 0L)!!
        assertEquals(12500, ride.fare)
        assertEquals(RidePayment.CASH, ride.payment)
        assertEquals(20, ride.commissionPct)
    }

    @Test
    fun tmapPrepaidIsFreeOfCommissionAndLogiTakesTwentyPercent() {
        assertEquals(0, RideParser.parse(assignedKakao, CallApp.TMAP.id, 0L)!!.commissionPct)
        assertEquals(20, RideParser.parse(assignedKakao, CallApp.LOGI.id, 0L)!!.commissionPct)
        assertEquals(20, RideParser.parse(assignedKakao, CallApp.COLMA.id, 0L)!!.commissionPct)
    }

    @Test
    fun offerPopupWithRejectButtonIsNotLogged() {
        val offer = listOf(
            "종료", "성동구 성수동2가", "5km", "거리순",
            "541m", "중랑구 신내동 신내동 산…", "16,000", "현금", "오픈콜 | 29분",
            "출발", "성수동2가 CU 성수에이스타워점",
            "도착", "서울 강남구 대치동 서울 강남구 선릉로82길 41",
            "약 15분 운행", "실제 수익", "카드 | 확정 | 18,400", "콜받도착",
            "거절", "1초 뒤 자동수락"
        )
        assertNull(RideParser.parse(offer, CallApp.KAKAO.id, 0L))
    }

    @Test
    fun offerWithoutAssignmentMarkIsNotLogged() {
        val offer = listOf(
            "콜 대기", "콜 수요 지도", "리스트", "설정",
            "출발", "용산동1가 전창기념관", "도착", "경기 수원 팔달구 우만동 월드메르디앙아파트",
            "약 36분 운행", "실제 수익", "카드 | 확정 | 41,600", "추천가",
            "닫기", "수락"
        )
        assertNull(RideParser.parse(offer, CallApp.KAKAO.id, 0L))
    }

    @Test
    fun screenWithoutFareIsIgnored() {
        val screen = listOf("배정 완료", "배정취소", "메뉴", "삼평동", "∨", "서초동", "고객")
        assertNull(RideParser.parse(screen, CallApp.KAKAO.id, 0L))
    }

    @Test
    fun screenWithoutAddressesIsIgnored() {
        val screen = listOf("배정 완료", "배정취소", "메뉴", "카드 | 확정", "35,200", "P", "고객")
        assertNull(RideParser.parse(screen, CallApp.KAKAO.id, 0L))
    }

    // ------------------------------- v1.0.22 — `도착지 → 도착지 ?` 가짜 줄 원천 차단

    /**
     * 주소가 아직 안 뜨고 `출발지`·`도착지` 라벨만 있는 콜 카드(제휴 070 콜에서 흔했다).
     * 예전 파서는 다음 줄 `도착지` 를 출발지로 읽어 `도착지 → 도착지 ?` 줄을 만들었다
     * (사용자 스크린샷 2026-12-11 — 매출 859,360원으로 부푼 주범).
     */
    private val labelOnlyScreen = listOf(
        "배정 완료", "배정취소", "메뉴",
        "제휴(070)", "070-1234-5678", "실수령 36,000원",
        "출발지", "도착지",
        "고객과 통화", "밀어서 고객에게 도착알림"
    )

    @Test
    fun labelOnlyCardMakesNoRide() {
        assertNull(RideParser.parse(labelOnlyScreen, CallApp.KAKAO.id, 0L))
    }

    @Test
    fun labelTextIsNeverReadAsAnAddress() {
        // 라벨이 앞에 있어도 진짜 주소는 그대로 읽는다.
        val screen = listOf(
            "배정 완료", "배정취소", "메뉴",
            "출발지", "도착지",
            "묵동", "먹골역 7호선 7번출구", "∨",
            "서울 중랑구 묵동", "소망어린이공원",
            "현금 | 확정", "16,000원"
        )
        val ride = RideParser.parse(screen, CallApp.KAKAO.id, 0L)!!
        assertEquals("묵동 먹골역 7호선 7번출구", ride.origin)
        assertEquals("서울 중랑구 묵동 소망어린이공원", ride.destination)
        assertTrue(ride.origin != "도착지" && ride.destination != "도착지")
    }

    /** 출발지·도착지 중 한쪽이 비면 운행일지에 넣지 않는다(v1.0.22). */
    @Test
    fun screenWithOnlyOneAddressIsIgnored() {
        val screen = listOf("배정 완료", "묵동 먹골역", "카드 | 확정", "16,000", "P", "고객")
        assertNull(RideParser.parse(screen, CallApp.KAKAO.id, 0L))
    }

    @Test
    fun sameScreenProducesTheSameFingerprint() {
        val a = RideParser.parse(assignedKakao, CallApp.KAKAO.id, 1L)!!
        val b = RideParser.parse(assignedKakao, CallApp.KAKAO.id, 999999L)!!
        assertEquals(a.fp, b.fp)
    }

    @Test
    fun packageBecomesCallAppId() {
        assertEquals(CallApp.KAKAO.id, RideParser.appForPackage("com.kakao.taxi.driver"))
        assertEquals(CallApp.KAKAO.id, RideParser.appForPackage("com.kakao.wheel.driver"))
        assertEquals(CallApp.TMAP.id, RideParser.appForPackage("com.skt.tmap.driver"))
        assertEquals(CallApp.COLMA.id, RideParser.appForPackage("com.colma.driver"))
        assertEquals(CallApp.LOGI.id, RideParser.appForPackage("com.logi.driver"))
    }

    // ------------------------------------ 카카오 T 대리 실제 화면 (2026-12-10 동생 실기기)

    /**
     * IMG_8908 — 카카오 T 대리(`com.kakao.wheel.driver`) 배정 완료 화면.
     * 묵동 먹골역 7호선 7번출구 → 서울 중랑구 묵동 소망어린이공원, 현금 | 확정 16,000원 · 수익 12,800.
     * 예전에는 이 패키지를 감시하지 않아 대리 콜·운행일지가 0건으로 남았다(v1.0.14 이전 버그).
     */
    private val assignedKakaoWheel = listOf(
        "배정 완료", "배정취소", "메뉴",
        "묵동", "먹골역 7호선 7번출구", "∨",
        "서울 중랑구 묵동", "소망어린이공원",
        "현금 | 확정", "16,000원", "수익 12,800",
        "고객과 통화", "고객과 메시지", "고객과 만날 장소 길찾기",
        "고객에게 위치정보가 공유됩니다.", "밀어서 고객에게 도착알림"
    )

    @Test
    fun parsesWheelDriverAssignedScreen() {
        // 화면 패키지 → 앱 id → 파싱까지 실제 흐름 그대로 잇는다.
        val appId = RideParser.appForPackage("com.kakao.wheel.driver")
        assertEquals(CallApp.KAKAO.id, appId)

        val ride = RideParser.parse(assignedKakaoWheel, appId, 0L)
        assertNotNull(ride)
        ride!!
        assertEquals(RideParser.Stage.ASSIGNED, ride.stage)
        assertEquals("묵동 먹골역 7호선 7번출구", ride.origin)
        assertEquals("서울 중랑구 묵동 소망어린이공원", ride.destination)
        assertEquals(16000, ride.fare)
        assertEquals(RidePayment.CASH, ride.payment)
        assertEquals(20, ride.commissionPct)
        assertEquals("normal", ride.grade)
    }

    /**
     * 2026-12-10 사용자 실제 테스트 알림 캡처 — 카카오 T 대리 버튼 문구 `바로 길안내` 가
     * 출발지 바로 다음 줄에 있어 출발지로 잘못 읽혔다(`바로 길안내 → 서울 중랑구 묵동 …`).
     * 버튼 문구는 주소가 아니므로 출발지는 그 위 줄이어야 한다.
     */
    @Test
    fun wayFindingButtonIsNotReadAsTheOrigin() {
        val screen = listOf(
            "배정 완료", "배정취소", "메뉴",
            "묵동", "아름드리치과의원", "바로 길안내",
            "∨",
            "서울 중랑구 묵동 아름드리치과의원", "현금 | 확정", "16,000원",
            "고객과 통화", "밀어서 고객에게 도착알림"
        )
        val ride = RideParser.parse(screen, CallApp.KAKAO.id, 0L)
        assertNotNull(ride)
        assertTrue("출발지가 버튼 문구가 아니어야 한다: ${ride!!.origin}", !ride.origin.contains("길안내"))
        assertEquals("묵동 아름드리치과의원", ride.origin)
        assertEquals("서울 중랑구 묵동 아름드리치과의원", ride.destination)
    }

    // ------------------------------------------------------- 3단계 생애주기

    @Test
    fun assignedScreenIsTheFirstStage() {
        assertEquals(RideParser.Stage.ASSIGNED, RideParser.stageOf(assignedKakao))
        // 티폰 배정 화면에는 `밀이서 고객에게 도착완료` 버튼과 `도착완료 해주세요` 안내가 있다 — 완료가 아니다.
        assertEquals(RideParser.Stage.ASSIGNED, RideParser.stageOf(assignedTPhone))
        assertEquals(RideParser.Stage.ASSIGNED, RideParser.stageOf(assignedTongtan))
    }

    @Test
    fun startedScreenIsRecognised() {
        val screen = listOf(
            "배정 완료", "운행중", "상평동 GS25 판교에미지점", "∨",
            "서울 서초구 서초동 마제스타시티", "카드 | 확정", "35,200", "P"
        )
        assertEquals(RideParser.Stage.STARTED, RideParser.stageOf(screen))
        assertEquals(RideParser.Stage.STARTED, RideParser.parse(screen, CallApp.KAKAO.id, 0L)!!.stage)
    }

    @Test
    fun completedScreenIsRecognised() {
        val screen = listOf(
            "운행 완료", "상평동 GS25 판교에미지점", "∨",
            "서울 서초구 서초동 마제스타시티", "카드 | 확정", "35,200", "P"
        )
        assertEquals(RideParser.Stage.COMPLETED, RideParser.stageOf(screen))
        assertEquals(RideParser.Stage.COMPLETED, RideParser.parse(screen, CallApp.KAKAO.id, 0L)!!.stage)
    }

    @Test
    fun plainScreenHasNoStage() {
        assertNull(RideParser.stageOf(listOf("콜 대기", "콜 수요 지도", "리스트", "설정")))
    }

    // ------------------------------------------------------------ 콜 등급

    @Test
    fun gradesAreReadFromTheScreen() {
        fun gradeWith(mark: String, app: String = CallApp.KAKAO.id) =
            RideParser.parse(listOf(mark) + assignedKakao, app, 0L)!!.grade

        assertEquals("normal", gradeWith("일반"))
        assertEquals("vip", gradeWith("프리미엄"))
        assertEquals("rec", gradeWith("추천가"))
        assertEquals("partner", gradeWith("제휴"))
        assertEquals("low", gradeWith("저단가"))
        assertEquals("home", gradeWith("귀가지원"))
        assertEquals("partner", gradeWith("070-1234-5678"))
        assertEquals("corp", gradeWith("법인", CallApp.LOGI.id))
        assertEquals("normal", gradeWith("일반", CallApp.LOGI.id))
        assertEquals("tmapcall", gradeWith("일반", CallApp.TMAP.id))
        assertEquals("partner", gradeWith("제휴", CallApp.TMAP.id))
    }

    @Test
    fun plainAssignmentDefaultsToNormalGrade() {
        assertEquals("normal", RideParser.parse(assignedKakao, CallApp.KAKAO.id, 0L)!!.grade)
    }

    @Test
    fun gradeBadgeIsKeptInBadges() {
        val ride = RideParser.parse(listOf("제휴") + assignedKakao, CallApp.KAKAO.id, 0L)!!
        assertTrue(ride.badges.contains("제휴"))
    }

    // ----------------------------------- 도착알림·운행종료 단계 (v1.0.20 사용자 제보)

    /**
     * 카카오 T 대리 4단계: `콜수락` → `도착알림` → `운행시작` → `운행종료`.
     * 도착알림을 누른 화면은 운행이 끝난 것이 아니고, 그 안의 버튼·상태 문구는 주소가 아니다.
     */
    private val arrivalNoticeScreen = listOf(
        "배정 완료", "배정취소", "메뉴",
        "묵동", "먹골역 7호선 7번출구", "∨",
        "서울 중랑구 묵동", "소망어린이공원",
        "현금 | 확정", "16,000원", "수익 12,800",
        "도착알림", "도착알림 완료", "출발지 도착", "대기중",
        "고객에게 도착알림", "밀어서 고객에게 도착알림"
    )

    @Test
    fun arrivalNoticeScreenKeepsTheRideOpen() {
        assertEquals(RideParser.Stage.ASSIGNED, RideParser.stageOf(arrivalNoticeScreen))
        val ride = RideParser.parse(arrivalNoticeScreen, CallApp.KAKAO.id, 0L)!!
        assertEquals(RideParser.Stage.ASSIGNED, ride.stage)
        assertEquals("묵동 먹골역 7호선 7번출구", ride.origin)
        assertEquals("서울 중랑구 묵동 소망어린이공원", ride.destination)
        assertEquals(16000, ride.fare)
    }

    @Test
    fun statusWordsAreNeverReadAsAddresses() {
        val screen = listOf(
            "배정 완료", "묵동", "아름드리치과의원", "∨",
            "서울 중랑구 묵동 소망어린이공원", "현금 | 확정", "16,000원",
            "도착알림", "도착완료", "출발지 도착", "대기중"
        )
        val ride = RideParser.parse(screen, CallApp.KAKAO.id, 0L)!!
        assertEquals("묵동 아름드리치과의원", ride.origin)
        assertEquals("서울 중랑구 묵동 소망어린이공원", ride.destination)
    }

    @Test
    fun settlementScreenIsTheCompletedStage() {
        val screen = listOf(
            "운행종료", "정산내역",
            "서울 중랑구 묵동 소망어린이공원", "카드 | 확정", "16,000", "P"
        )
        assertEquals(RideParser.Stage.COMPLETED, RideParser.stageOf(screen))
    }

    // ------------------------------- v1.0.30: 넘기기 콜 제안 · 콜 대기 · 배정되지 않음 (IMG_8956·IMG_8957)

    /**
     * IMG_8957 — `넘기기 | 👑 확인` 단독배정·추천가 콜 제안.
     * 뒤에 깔린 콜 목록의 `배정 완료` 글자가 같이 읽혀도, 아직 잡지 않은 콜이므로 일지에 넣지 않는다.
     */
    private val skipOfferScreen = listOf(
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
        "P",
        "배정 완료"
    )

    @Test
    fun skipOfferPopupIsNotLoggedEvenWithAssignmentBehindIt() {
        assertNull(RideParser.parse(skipOfferScreen, CallApp.KAKAO.id, 0L))
        // 접근성 서비스는 이 화면을 '콜 제안' 으로 보고 배정 화면 추적을 멈춰야 한다.
        assertTrue(com.aicallradar.app.data.ScreenLabels.looksLikeOffer(skipOfferScreen))
    }

    /** IMG_8956 — 콜 대기 메인 화면은 콜 생애주기 화면이 아니다. */
    @Test
    fun waitingScreenHasNoStage() {
        val waiting = listOf(
            "콜 찾기 종료", "메뉴",
            "서울 송파구 방이동 64 GS25 방이중앙점",
            "프로 단독배정 적용중...", "남은시간 39분 24초",
            "귀가지원콜", "강남구 자동수락 중",
            "단독배정권", "적용 중", "선호도착지", "14개", "이벤트", "참여가능",
            "콜 수요 지도", "나의 예약", "0건", "콜 리스트"
        )
        assertNull(RideParser.stageOf(waiting))
        assertNull(RideParser.parse(waiting, CallApp.KAKAO.id, 0L))
    }

    /**
     * 사용자 설명(2026-12-12): "넘기기 안 해도 시간 지나가면 그냥 배정이 안 되기도 해."
     * 제안 팝업이 만료되며 뜨는 `배정되지 않았습니다`·`다른 기사에게 배정`·`시간 초과` 안내는
     * 배정 완료도, 새 수신 콜도 아니다.
     */
    @Test
    fun unassignedNoticesAreNeverAssigned() {
        val expired = listOf(
            "배정되지 않았습니다", "다른 기사에게 배정되었습니다",
            "출발", "서울 강남구 신사동 629-34",
            "도착", "경기 안산 단원구 성곡동",
            "실제수익", "카드 | 확정", "54,400"
        )
        assertNull(RideParser.stageOf(expired))
        assertNull(RideParser.parse(expired, CallApp.KAKAO.id, 0L))
        assertTrue(RideParser.isRideLifecycleScreen(expired))

        val timedOut = listOf(
            "시간 초과", "유효시간이 지났습니다", "배정 완료",
            "출발", "서울 강남구 신사동 629-34",
            "도착", "경기 안산 단원구 성곡동",
            "카드 | 확정", "54,400"
        )
        assertNull(RideParser.stageOf(timedOut))
        assertNull(RideParser.parse(timedOut, CallApp.KAKAO.id, 0L))
    }

    /** 대리 요금이 될 수 없는 8,000원 미만 금액(전화번호 일부)은 배정 화면 요금으로 읽지 않는다. */
    @Test
    fun tinyAmountFromAPhoneNumberIsNotAFare() {
        val screen = listOf(
            "배정 완료", "제휴(070)", "070-4888-1234",
            "출발", "서울 강남구 암구정동 100",
            "도착", "서울 구로구 가리봉동 50"
        )
        assertNull(RideParser.parse(screen, CallApp.KAKAO.id, 0L))
    }

    /** `운행종료` 확인 팝업·정산 화면은 이미 잠은 콜 — 접근성 서비스가 새 수신 콜로 세지 않게 한다. */
    @Test
    fun lifecycleScreensAreNotNewIncomingCalls() {
        assertTrue(RideParser.isRideLifecycleScreen(listOf("운행종료", "정산내역", "결제 완료")))
        assertTrue(RideParser.isRideLifecycleScreen(listOf("도착알림 완료", "고객에게 도착알림")))
        assertTrue(RideParser.isRideLifecycleScreen(listOf("배정이 취소되었습니다")))
        // 콜 제안 카드(수락/거절)는 아직 잠지 않은 콜이므로 여기에 걸리면 안 된다.
        val offer = listOf(
            "출발", "성수동2가 CU 성수에이스타워점", "도착", "강남구 대치동 선릉로82길 41",
            "18,400", "현금", "거절", "수락"
        )
        assertTrue(!RideParser.isRideLifecycleScreen(offer))
    }
}
