package com.aicallradar.app.data

/**
 * 기사 앱 화면에 찍히는 **등급 이름·화면 이름**을 가리는 규칙 (v1.0.28).
 *
 * 사용자 제보(2026-12-12, 동생 폰 스크린샷 `IMG_8948`): 운행일지에
 * `프리미엄 → 예약콜 리스트`, `신사동 → 예약콜 리스트` 같은 줄이 쌓여 `52건 · 1,616,208원`으로
 * 매출이 부풀었다. 카카오 T 대리에서 예약콜 목록 화면을 열어 보기만 해도
 * ① 화면 이름 `예약콜 리스트` 가 도착지로, ② 등급 배지 `프리미엄` 이 출발지로 읽혔고,
 * ③ 그 화면에 있던 `배정 완료` 글자 때문에 `콜을 잡은 화면`으로 오인됐다.
 *
 * 그래서 등급 이름과 화면 이름을 한 곳에 모아 **주소로도, 콜을 잡은 표시로도 쓰지 않는다**.
 * [CallParser]·[RideParser]·[RideMerge]·[com.aicallradar.app.CallAccessibilityService] 가 같이 쓴다.
 */
object ScreenLabels {

    /** 줄 하나를 비교하기 좋게 — 공백·줄임표·화살표 기호를 떼고 붙인다. */
    fun compact(text: String): String =
        text.replace(" ", "").replace("\u00A0", "")
            .trim('·', '|', '>', ':', '-', '…', ',', '(', ')', '[', ']')

    /** 카카오T 등급 배지로 쓰이는 낱말 — 이 낱말만 있는 줄은 주소가 아니다. */
    private val GRADE_WORDS = listOf(
        "귀가지원", "귀가지원콜",
        "프리미엄", "프리미엄콜", "VIP", "VIP콜",
        "추천가", "추천가콜",
        "일반", "일반콜",
        "저단가", "저단가콜", "칼질", "칼질콜",
        "제휴", "제휴콜", "제휴(070)", "제휴070"
    )

    /**
     * 예약콜 화면의 이름 — **콜을 잡은 화면이 아니고 주소도 아니다**(v1.0.28).
     *
     * 카카오 T 대리에는 화면 아래 `예약콜` 탭이 늘 떠 있어 그 낱말만으로는 화면을 가릴 수 없다.
     * 그래서 목록·내역을 뜻하는 말이 함께 붙은 이름만 화면 이름으로 본다.
     */
    private val RESERVED_SCREEN_NAMES = listOf(
        "예약콜리스트", "예약콜목록", "예약콜내역", "예약콜관리", "예약리스트", "예약목록"
    )

    /** 이 줄이 등급 배지인가 — `프리미엄`, `제휴(070)`, `추천가 19,300` 처럼 낱말 뒤에 기호·숫자만 붙은 줄. */
    fun isGradeLabel(text: String): Boolean {
        val t = compact(text)
        if (t.isEmpty()) return false
        for (raw in GRADE_WORDS) {
            val w = compact(raw)
            if (t.equals(w, ignoreCase = true)) return true
            if (!t.startsWith(w, ignoreCase = true)) continue
            val rest = t.substring(w.length)
            // `프리미엄(070)`·`추천가 19,300` — 배지 낱말 뒤에 한글이 없으면 같은 배지다.
            if (rest.none { it in '가'..'힣' }) return true
        }
        return false
    }

    /** 이 줄이 예약콜 화면 이름·탭인가 — `예약콜 리스트`, `예약콜`, `예약콜 목록`. */
    fun isReservedLabel(text: String): Boolean {
        val t = compact(text)
        if (t.isEmpty()) return false
        if (t.startsWith("예약콜")) return true
        if (t == "예약" || t == "리스트" || t == "목록") return true
        return RESERVED_SCREEN_NAMES.any { t == it }
    }

    /**
     * 이 화면이 **예약콜 목록·내역 화면**인가 — 운행일지·수신 콜 어디에도 넣지 않는다(v1.0.28).
     *
     * 목록 화면에는 예약된 콜 카드들이 `배정 완료` 표시와 함께 늘어서 있어, 배정 화면으로 오인되면
     * 목록을 볼 때마다 운행일지에 가짜 운행이 한 줄씩 쌓인다(사용자 제보).
     */
    fun isReservedCallScreen(lines: List<String>): Boolean {
        val joined = lines.joinToString("\n") { compact(it) }
        if (joined.isEmpty()) return false
        if (RESERVED_SCREEN_NAMES.any { joined.contains(it) }) return true
        // `예약콜` 탭과 `목록` 글자가 함께 보이면 예약콜을 골라 보는 화면이다.
        // `리스트` 로는 가리지 않는다 — 콜 대기 화면에도 `리스트 설정` 글자와 `예약콜` 탭이 늘 있어서,
        // 진짜 콜 카드를 예약콜 화면으로 오인해 놓칠 수 있다(2026-12-12).
        return joined.contains("예약콜") && joined.contains("목록")
    }

    /**
     * 콜 제안 팝업의 **넘기기** 버튼인가 (v1.0.30).
     *
     * 단독배정·추천가 콜은 `거절 · 수락` 대신 `넘기기 · 확인` 으로 뜬다(2026-12-12 `IMG_8957`:
     * `서울 강남구 신사동 629-34`, `새로고침`, `넘기기`, `확인`, `도보 694m / 약 10분`,
     * `신사동 희스토리`, `경기 안산 단원구 성곡동 …`, `약 66분 운행`, `추천가`, `카드 | 확정`, `54,400 P`).
     * 이 화면을 콜 제안으로 가리지 못하면 뒤에 깔린 콜 목록의 `배정 완료` 글자 때문에
     * 잡지도 않은 콜이 운행일지에 한 줄씩 쌓인다(제휴(070) 가짜 줄의 원인).
     */
    private fun isSkipButton(t: String): Boolean = t == "넘기기" || t == "넘기기>" || t == "건너뛰기"

    /**
     * `1초 뒤 자동수락` 처럼 **제안 팝업에 붙는 자동수락 문구**인가.
     *
     * 콜 대기 화면에는 `강남구 자동수락 중` 이 늘 떠 있다(`IMG_8956`). 그것까지 제안으로 읽으면
     * 대기 화면이 늘 '콜 제안' 이 되어 배정 완료 화면의 운행 추적까지 막힌다(2026-12-12 제보).
     */
    private fun isAutoAcceptCountdown(t: String): Boolean =
        t.contains("자동수락") && !t.contains("자동수락중")

    /**
     * 아직 잡지 않은 콜 제안 화면(거절·수락 또는 넘기기·확인)인가.
     *
     * 예약콜 목록 위로 새 콜 제안이 떠도 그 콜은 잡아야 하므로, 예약콜 화면 차단보다 이 판정이 먼저다.
     */
    fun looksLikeOffer(lines: List<String>): Boolean {
        for (raw in lines) {
            val t = raw.replace(" ", "").replace("\u00A0", "")
            if (t == "거절" || t == "수락" || t == "콜받기") return true
            if (isSkipButton(t)) return true
            if (isAutoAcceptCountdown(t)) return true
        }
        return false
    }

    /**
     * **지금 화면에 뜬 새 콜 제안**인가 — 예약콜 화면 차단을 풀어 줄지 정할 때 쓴다(v1.0.28).
     *
     * 진짜 콜 제안에는 `거절`·`수락` 이 함께 있다. 예약콜 상세 화면의 `콜받기` 는
     * 아직 잡지 않은 콜이지만 지금 뜬 새 콜 제안도 아니므로, 이 판정에서는 제안으로 보지 않는다.
     * v1.0.30 — `넘기기`·`확인` 으로 뜨는 단독배정·추천가 콜 제안도 여기에 넣는다.
     */
    fun looksLikeLiveOffer(lines: List<String>): Boolean {
        for (raw in lines) {
            val t = raw.replace(" ", "").replace("\u00A0", "")
            if (t == "거절" || t == "수락") return true
            if (isSkipButton(t)) return true
            if (isAutoAcceptCountdown(t)) return true
        }
        return false
    }

    /**
     * **확실한** 콜 제안 팝업인가 — `거절`+`수락` 이 함께 있거나, `넘기기`(+`확인`)이 있는 화면(v1.0.30).
     *
     * [looksLikeOffer] 는 `콜받기`·`자동수락` 같은 한 글자만으로도 참이 되어, 콜 대기 화면이나
     * 예약콜 상세 화면에서 과하게 참이 된다. 운행일지·수신 콜을 가릴 때는 이 판정을 쓴다.
     */
    fun looksLikeStrictOffer(lines: List<String>): Boolean {
        var reject = false
        var accept = false
        var skip = false
        for (raw in lines) {
            val t = raw.replace(" ", "").replace("\u00A0", "")
            if (t == "거절") reject = true
            if (t == "수락") accept = true
            if (isSkipButton(t)) skip = true
        }
        return skip || (reject && accept)
    }

    /**
     * **배정되지 않은 콜**을 알리는 화면 문구 (v1.0.30).
     *
     * 사용자 설명(2026-12-12): "넘기기 안 해도 시간 지나가면 그냥 배정이 안 되기도 해."
     * 콜 제안 팝업이 시간이 다 돼 사라지며 `배정되지 않았습니다`·`다른 기사에게 배정` 같은 안내를
     * 띄우는데, 그 화면에 남은 주소·요금을 운행일지(배정 완료)로 읽으면 타지도 않은 콜이 쌓인다.
     */
    private val UNASSIGNED_WORDS = listOf(
        "배정되지", "배정되지않", "배정실패", "배정이안", "배정이 안", "미배정", "다른기사", "다른 기사",
        "시간이만료", "시간이 만료", "시간만료", "시간 만료", "시간초과", "시간 초과", "유효시간"
    )

    /** 이 화면이 `배정되지 않음` 안내인가 — 콜을 잡은 화면도, 새로 뜬 콜도 아니다. */
    /**
     * **출발지 도착알림** 화면인가 (v1.0.32).
     *
     * 카카오 T 대리는 콜수락 → `도착알림` → `운행시작` → `운행종료` 4단계다. `도착알림` 화면을 거쳤다는 것은
     * 곧 운행 시작 버튼을 누를 차례라는 뜻이라, 그 뒤 내비 앱이 앞으로 나오면 운행 시작으로 본다
     * ([RideTap.isNavApp], [com.aicallradar.app.data.RideTracker.onNavOpened]).
     */
    private val ARRIVAL_WORDS = listOf(
        "도착알림", "도착 알림", "고객에게도착", "고객에게 도착", "고객도착", "고객 도착",
        "출발지도착", "출발지 도착"
    )

    fun isArrivalNotice(lines: List<String>): Boolean {
        for (raw in lines) {
            val t = raw.replace(" ", "").replace("\u00A0", "")
            if (t.isEmpty()) continue
            // `밀어서 고객에게 도착알림` 은 **배정 완료 화면에도 떠 있는 다음 단계 버튼**이다.
            // 그것까지 도착으로 읽으면 배정 직후 `바로 길안내` 내비 전환이 운행 시작으로 오인된다.
            if (t.contains("밀어서")) continue
            if (ARRIVAL_WORDS.any { t.contains(it.replace(" ", "")) }) return true
        }
        return false
    }

    /**
     * **콜이 취소됐다**는 안내인가 (v1.0.32).
     *
     * 배정 완료 화면에는 `배정취소` **버튼이 늘 떠 있어서** 그 글자만으로는 취소로 볼 수 없다
     * (2026-12-12 실기기 캡처: `배정 완료`, `배정취소`, `메뉴`). 그래서 끝난 일을 알리는
     * 어미(`취소되었습니다`·`취소됐습니다`·`취소 완료`)가 붙은 줄만 취소로 본다.
     * `배정취소가능` 배지도 여기에 걸리지 않는다.
     */
    private val CANCEL_WORDS = listOf(
        "취소되었", "취소됐", "취소했", "취소하셨", "배정이취소", "배차가취소", "콜이취소", "고객이취소", "고객취소",
        "취소완료", "취소처리", "취소 처리"
    )

    fun isCancellationNotice(lines: List<String>): Boolean {
        for (raw in lines) {
            val t = raw.replace(" ", "").replace("\u00A0", "")
            if (t.isEmpty()) continue
            if (t == "배정취소" || t == "배차취소") continue // 버튼 글자 그대로 — 아직 취소된 것이 아니다
            if (CANCEL_WORDS.any { t.contains(it.replace(" ", "")) }) return true
        }
        return false
    }

    /**
     * **콜 대기(콜 받기) 화면**인가 (v1.0.32).
     *
     * 2026-12-12 실기기 캡처 `IMG_8956` 의 콜 대기 화면에는 `콜 찾기 종료`(왼쪽 위),
     * `프로 단독배정 적용중...`, `콜 리스트` 탭이 함께 떠 있다. 그중 **대기 화면에만 있는**
     * `콜 찾기 종료`·`프로 단독배정` 만 본다 — `콜 리스트` 는 다른 화면에도 탭으로 깔려서 쓰지 않는다.
     *
     * 운행 중(`startedAt > 0`)에 이 화면으로 돌아왔다는 것은 `운행 완료` 를 누르고 일지 화면이 아니라
     * 콜 받기 화면으로 나왔다는 뜻이라, 그때 운행을 마무리한다
     * ([com.aicallradar.app.data.RideTracker.onCallWaitingScreen]).
     */
    private val WAITING_WORDS = listOf("콜찾기종료", "프로단독배정")

    fun isCallWaitingScreen(lines: List<String>): Boolean {
        for (raw in lines) {
            val t = raw.replace(" ", "").replace("\u00A0", "")
            if (t.isEmpty()) continue
            if (WAITING_WORDS.any { t.contains(it) }) return true
        }
        return false
    }

    fun isUnassignedNotice(lines: List<String>): Boolean {
        for (raw in lines) {
            val t = raw.replace(" ", "").replace("\u00A0", "")
            if (t.isEmpty()) continue
            if (UNASSIGNED_WORDS.any { t.contains(it.replace(" ", "")) }) return true
        }
        return false
    }
}
