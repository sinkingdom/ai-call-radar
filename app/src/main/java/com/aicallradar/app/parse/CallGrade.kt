package com.aicallradar.app.parse

import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.CallType
import com.aicallradar.app.data.ScreenLabels

/**
 * 콜 등급 판정 — **수신 콜([CallParser])과 운행일지([RideParser])가 같은 규칙**을 쓴다(v1.0.28).
 *
 * v1.0.27 까지는 두 파서가 서로 다른 규칙을 들고 있었다:
 *  - [CallParser] 는 `귀가지원 → 프리미엄 → 추천가 → 일반 → 저단가 → 제휴(070)` 순서로,
 *    등급 낱말이 화면 **어디에 있어도** 그 낱말이 보이면 그 등급으로 잡았다.
 *  - [RideParser] 는 `제휴(070)` 를 **맨 앞에** 봤고, `T 전화` 를 제휴로 보지 않았으며,
 *    로지·콜마너에서는 `추천` 이라는 글자만으로 추천가(rec)로 잡았다.
 * 그래서 같은 콜이 수신 콜에서는 `추천가`, 운행일지에서는 `제휴(070)` 처럼 갈렸다
 * (`CallDedupe` 주석의 2026-12-10 실기기 기록: 같은 콜이 `추천가` → `제휴(070)` → `일반` 으로 읽혔다).
 *
 * v1.0.28 부터는
 * ① 두 파서가 이 객체 하나를 쓰고,
 * ② 등급은 화면 **아무 곳의 글자**가 아니라 **등급 배지 줄**(`프리미엄`·`제휴(070)`·`일반` …)로만 읽으며,
 * ③ 배지가 없을 때만 070 번호·`T 전화` 같은 확실한 표시로 내려간다.
 * 카카오T 등급 우선순위는 사용자가 정한 그대로다 — 귀가지원 → 프리미엄 → 추천가 → 일반 → 저단가 → 제휴.
 */
object CallGrade {

    /** 사용자가 정한 카카오T 등급 우선순위 — 배지가 여럿 보이면 앞의 것이 이긴다. */
    private val KAKAO_ORDER = listOf(
        CallType.HOME, CallType.VIP, CallType.REC, CallType.NORMAL, CallType.LOW, CallType.PARTNER
    )

    /**
     * 등급 배지 낱말과 그 등급.
     *
     * 카카오T 대리는 등급을 **배지 한 줄**로 찍는다(2026-12-08 실기기 `IMG_8767`·`IMG_8768`:
     * `추천가`·`귀가지원 콜`·`콜받도착`, `IMG_8912`: `제휴`, `프로 단독배정`).
     * 반면 배정 완료 화면(`IMG_8764`·`IMG_8765`)에는 등급 글자가 아예 없고 **금액 색**만 다르다 —
     * 그래서 배정 화면에서 등급을 못 읽으면 수신 콜 기록의 등급을 이어받는다([RideParser] 호출부).
     */
    private val BADGES: List<Pair<CallType, List<String>>> = listOf(
        CallType.HOME to listOf("귀가지원", "귀가지원콜"),
        CallType.VIP to listOf("프리미엄", "프리미엄콜", "VIP", "VIP콜"),
        CallType.REC to listOf("추천가", "추천가콜"),
        CallType.NORMAL to listOf("일반", "일반콜"),
        CallType.LOW to listOf("저단가", "저단가콜", "칼질", "칼질콜"),
        CallType.PARTNER to listOf("제휴", "제휴콜", "제휴(070)", "제휴070")
    )

    /** 제휴 콜 화면에 적히는 070 번호 — 배지가 없을 때 제휴를 가리는 마지막 근거. */
    private val phone070 = Regex("""(^|[^0-9])0?70[\s\-)]?\d{3,4}[\s\-]?\d{4}""")

    /**
     * 이 줄이 [type] 의 배지 줄인가.
     *
     * `프리미엄`·`제휴(070)` 처럼 낱말만 있는 줄, 또는 낱말 뒤에 기호·숫자만 붙은 줄(`추천가 19,300`)을
     * 배지로 본다. 낱말 뒤에 한글이 이어지면(`일반 콜 안내`, `프리미엄 혜택`) 배지가 아니다 —
     * 화면 안내문이나 필터 글자를 배지로 읽어 콜 등급을 바꾸지 않게 하기 위해서다.
     */
    private fun isBadgeLine(line: String, type: CallType): Boolean {
        val t = ScreenLabels.compact(line)
        if (t.isEmpty()) return false
        for (raw in BADGES.first { it.first == type }.second) {
            val w = ScreenLabels.compact(raw)
            if (t.equals(w, ignoreCase = true)) return true
            if (!t.startsWith(w, ignoreCase = true)) continue
            val rest = t.substring(w.length)
            if (rest.none { it in '가'..'힣' }) return true
        }
        return false
    }

    /** 화면에서 배지 줄로 읽힌 등급들 — 화면에 나온 순서. */
    private fun badgeGrades(lines: List<String>): LinkedHashSet<CallType> {
        val found = LinkedHashSet<CallType>()
        for (line in lines) {
            for ((type, _) in BADGES) {
                if (isBadgeLine(line, type)) {
                    found.add(type)
                    break
                }
            }
        }
        return found
    }

    /** `T 전화` 로 바뀌어 올라온 제휴 콜 — 사용자 정정(2026-12-11): "티전화도 제휴콜이다." */
    private fun isTcall(compactJoined: String): Boolean = compactJoined.contains("T전화")

    /**
     * 화면 글자들 → 콜 등급.
     *
     * 앱마다 등급 체계가 다르다.
     *  - 카카오T : 여섯 등급(귀가지원·프리미엄·추천가·일반·저단가·제휴)
     *  - 티맵    : 제휴(오픈콜) / 티맵콜 둘
     *  - 로지·콜마너 : 법인 / 일반 둘 (추천가 등급이 없다 — `추천` 글자로 등급을 바꾸지 않는다)
     */
    fun of(lines: List<String>, app: CallApp): CallType {
        val joined = lines.joinToString("\n") { ScreenLabels.compact(it) }
        return when (app) {
            CallApp.TMAP -> if (joined.contains("제휴") || joined.contains("오픈콜")) {
                CallType.PARTNER
            } else {
                CallType.TMAPCALL
            }
            CallApp.LOGI, CallApp.COLMA ->
                if (joined.contains("법인")) CallType.CORP else CallType.NORMAL
            CallApp.KAKAO -> kakao(lines, joined)
        }
    }

    private fun kakao(lines: List<String>, joined: String): CallType {
        val found = badgeGrades(lines)
        // T 전화로 바뀐 제휴 콜 — 프리미엄·추천가·귀가지원 배지가 함께 보이면 그 등급을 먼저 믿는다.
        if (isTcall(joined) && found.none { it == CallType.HOME || it == CallType.VIP || it == CallType.REC }) {
            return CallType.PARTNER
        }
        if (found.isNotEmpty()) return KAKAO_ORDER.first { it in found }
        // 배지가 없어도 070 번호가 찍힌 화면은 제휴 콜이다.
        if (phone070.containsMatchIn(joined)) return CallType.PARTNER
        return CallType.NORMAL
    }

    /**
     * 이 화면에서 등급을 **화면 글자로** 알아냈는가.
     *
     * false 면 화면에 등급 표시가 없다는 뜻이다(카카오T 배정 완료 화면은 금액 색만 다르다).
     * 그때는 같은 콜의 수신 콜 기록에 남은 등급을 이어받아, 수신 콜과 운행일지가 같은 등급을 보이게 한다.
     */
    fun fromScreen(lines: List<String>, app: CallApp): Boolean {
        val joined = lines.joinToString("\n") { ScreenLabels.compact(it) }
        return when (app) {
            CallApp.TMAP -> joined.contains("제휴") || joined.contains("오픈콜")
            CallApp.LOGI, CallApp.COLMA -> joined.contains("법인")
            CallApp.KAKAO -> badgeGrades(lines).isNotEmpty() || isTcall(joined) || phone070.containsMatchIn(joined)
        }
    }
}
