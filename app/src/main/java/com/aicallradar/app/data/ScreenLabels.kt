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
     * 아직 잡지 않은 콜 제안 화면(수락/거절)인가.
     *
     * 예약콜 목록 위로 새 콜 제안이 떠도 그 콜은 잡아야 하므로, 예약콜 화면 차단보다 이 판정이 먼저다.
     */
    fun looksLikeOffer(lines: List<String>): Boolean {
        for (raw in lines) {
            val t = raw.replace(" ", "").replace("\u00A0", "")
            if (t == "거절" || t == "수락" || t == "콜받기") return true
            if (t.contains("자동수락")) return true
        }
        return false
    }

    /**
     * **지금 화면에 뜬 새 콜 제안**인가 — 예약콜 화면 차단을 풀어 줄지 정할 때 쓴다(v1.0.28).
     *
     * 진짜 콜 제안에는 `거절`·`수락` 이 함께 있다. 예약콜 상세 화면의 `콜받기` 는
     * 아직 잡지 않은 콜이지만 지금 뜬 새 콜 제안도 아니므로, 이 판정에서는 제안으로 보지 않는다.
     */
    fun looksLikeLiveOffer(lines: List<String>): Boolean {
        for (raw in lines) {
            val t = raw.replace(" ", "").replace("\u00A0", "")
            if (t == "거절" || t == "수락") return true
            if (t.contains("자동수락")) return true
        }
        return false
    }
}
