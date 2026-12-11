package com.aicallradar.app.parse

import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.RideMerge
import com.aicallradar.app.data.RidePayment
import com.aicallradar.app.data.RideRules
import com.aicallradar.app.data.ScreenLabels

/**
 * 기사 앱의 **배정 완료(수락된) 화면**을 읽어 운행일지 한 건으로 해석한다.
 *
 * 화면을 읽기만 하고 아무 것도 누르지 않는다(자동 수락·제스처 없음).
 * 콜 제안 팝업(수락/거절 버튼이 있는 화면)은 아직 잡지 않은 콜이므로 일지에 넣지 않는다.
 */
object RideParser {

    /** 배정 → 운행 시작 → 완료, 콜 하나의 세 단계. */
    enum class Stage { ASSIGNED, STARTED, COMPLETED }

    data class ParsedRide(
        val app: String,
        val origin: String,
        val destination: String,
        val fare: Int,
        val payment: String,
        val commissionPct: Int,
        val badges: List<String>,
        val fp: String,
        val raw: String,
        /** 이 화면이 콜 생애주기의 어디인가. */
        val stage: Stage = Stage.ASSIGNED,
        /** 콜 등급 id(CallType) — "normal"·"partner"·"rec"·"vip"·"low"·"home"·"corp"·"tmapcall". */
        val grade: String = "",
        /**
         * 등급을 **화면 글자로** 알아냈는가(v1.0.28).
         *
         * 카카오T 배정 완료 화면은 등급을 금액 색으로만 보여 주고 글자로는 찍지 않는다(`IMG_8764`).
         * false 면 운행일지 쪽이 같은 콜의 수신 콜 기록에 남은 등급을 이어받는다.
         */
        val gradeFromScreen: Boolean = true
    )

    private val AMOUNT = Regex("""(?<![\d,])(\d{1,3}(?:,\d{3})+|\d{4,6})(?![\d,])""")
    private val TIME_UNIT = Regex("""\d+\s*(초|분|시간|km|m)\b""")
    private val PRICE = Regex("""\d[\d,]{3,}\s*(원|P)""")

    /** 배정 완료 화면에만 나오는 표시들 — 하나라도 있으면 '잡은 콜'로 본다. */
    private val ASSIGNED_MARKS = listOf(
        "배정완료", "배정 완료",
        // 로지(D1/D2/D3): 콜을 잠으면 `상세배차정보` 화면에 전화·지도·경로안내·`완료처리` 버튼이 뜬다.
        // 이 화면은 운행이 끝난 것이 아니라 **잠은 콜의 진행 화면**이다(v1.0.20).
        "상세배차정보", "상세 배차정보"
    )

    /** 운행 시작 — 고객을 태우고 달리기 시작한 화면. */
    private val STARTED_MARKS = listOf("운행중", "운행 중", "운행시작", "운행 시작", "탑승완료", "탑승 완료", "픽업완료", "픽업 완료")

    /** 운행 완료 — 정산·완료 화면. */
    private val COMPLETED_MARKS = listOf(
        "운행완료", "운행 완료", "운행종료", "운행 종료", "정산완료", "정산 완료", "정산내역", "정산 내역"
    )

    /**
     * 이미 잡은 콜의 진행·종료 화면 문구 (v1.0.20).
     *
     * `운행종료` 확인 팝업·정산·결제 완료 화면은 단계 표시(`배정 완료`·`운행중`)가 없는 것이 있어서
     * `stageOf` 가 null 을 돌려준다. 그때 일반 콜 파서([com.aicallradar.app.parse.CallParser])로 내려가면
     * 그 화면의 요금·출발·도착이 **새 수신 콜**로 잡힌다(사용자 제보: "마지막에 운행종료 누를 때도 잡힌 것 같아").
     * 그래서 이런 문구가 보이는 화면은 콜 제안 화면이 아닌 한 새 콜로 세지 않는다.
     */
    private val LIFECYCLE_NOISE = listOf(
        "운행종료", "운행 종료", "운행완료", "운행 완료", "정산완료", "정산 완료", "정산내역", "정산 내역",
        "운행중", "운행 중", "탑승완료", "탑승 완료", "운행시작", "운행 시작",
        "도착알림", "도착 알림", "도착완료", "도착 완료", "고객에게 도착", "고객 도착",
        "배정취소", "배정 취소", "배정이 취소", "배차취소", "배차 취소", "배정 완료", "배정완료",
        // 배정되지 않은 콜 안내 (v1.0.30) — 새로 뜬 콜도, 잡은 콜도 아니다.
        "배정되지", "배정 실패", "배정실패", "배정이 안", "미배정", "다른 기사",
        "시간이 만료", "시간 초과", "유효시간"
    )

    /**
     * 완료 표시처럼 보이지만 완료가 아닌 줄 — 버튼 문구와 안내문.
     *
     * 배정 화면에는 `밀어서 고객에게 도착알림`(다음 단계 버튼)과
     * `출발지에 도착하시면 도착완료 해주세요.`(안내)가 같이 있어서, 이것을 완료로 읽으면
     * 잡자마자 운행이 끝난 것으로 기록된다. 그래서 완료 표시는 그런 줄을 빼고 본다.
     */
    private val COMPLETED_NOISE = listOf(
        "밀어서", "도착하시면", "해주세요", "해 주세요", "도착알림", "도착 알림", "출발지에",
        "버튼", "누르면", "미세요",
        // 로지 `완료처리` — 운행을 마친 뒤 누르는 버튼이라 배정 직후 화면에도 있다. 완료 표시가 아니다.
        "완료처리", "완료 처리"
    )

    /** 아직 잡지 않은 콜 제안 화면(거절/수락, 단독배정·추천가의 넘기기/확인) — 일지에 넣으면 안 된다. */
    private val OFFER_MARKS = listOf("거절", "자동수락", "넘기기")

    /**
     * **배정되지 않은 콜** 안내 화면 (v1.0.30).
     *
     * 사용자 설명(2026-12-12): "넘기기 안 해도 시간 지나가면 그냥 배정이 안 되기도 해."
     * 제안 팝업이 만료되면 `배정되지 않았습니다`·`시간 초과` 같은 안내가 뜨는데, 그 화면에 남은
     * 주소·요금을 배정 완료로 읽으면 타지도 않은 콜이 운행일지에 쌓인다. 화면 글자 판정은
     * [ScreenLabels.isUnassignedNotice] 한 곳에서 한다.
     */
    private val UNASSIGNED_NOISE = listOf(
        "배정되지", "배정 실패", "배정실패", "배정이 안", "미배정", "다른 기사",
        "시간이 만료", "시간 초과", "유효시간"
    )

    /**
     * 상태·버튼 문구 — **주소가 아니다** (v1.0.20).
     *
     * 배정 화면에는 `도착알림`(버튼) · `도착완료`(상태) · `출발지 도착` · `고객에게 도착알림` 같은 줄이
     * 주소 바로 위·아래에 붙는다. `도착`·`출발` 라벨로 시작한다고 그 줄을 주소로 읽으면,
     * 출발지가 `도착` · 도착지가 `완료` 처럼 잡혀 지문(`fp`)이 달라지고 같은 콜이 운행일지에 두 건으로
     * 남는다(사용자 제보: "고객한테 도착 알림 버튼을 누르면 또 잡히고").
     */
    private val STATUS_NOISE = listOf(
        "도착알림", "도착 알림", "도착완료", "도착 완료", "도착하시면", "도착해주세요", "도착 해주세요",
        "출발지도착", "출발지 도착", "고객도착", "고객 도착", "고객에게", "대기중", "대기 중",
        "운행중", "운행 중", "운행시작", "운행 시작", "탑승완료", "탑승 완료", "픽업완료", "픽업 완료",
        "운행완료", "운행 완료", "운행종료", "운행 종료", "정산완료", "정산 완료",
        "밀어서", "미세요", "버튼", "누르면", "해주세요", "해 주세요",
        // 로지 상세배차정보 화면의 버튼들 — 주소가 아니다.
        "완료처리", "완료 처리", "배차취소", "배차 취소", "상세배차정보",
        // 콜 대기 화면의 `강남구 자동수락 중` — 상태 문구다(v1.0.30 `IMG_8956`).
        "자동수락"
    )

    private val ORIGIN_LABELS = listOf("출발지", "출발", "픽업", "승차지")
    private val DEST_LABELS = listOf("도착지", "도착", "하차지", "목적지")

    private val ARROWS = listOf("∨", "⌄", "▼", "▽", "﹀", "ᐯ", "V", "v", "↓")

    private val UI_NOISE = listOf(
        "배정", "메뉴", "고객", "운영센터", "상황실", "메모", "길찾기", "위치정보",
        "무료보험", "무료 보험", "카드", "확정", "잔여", "취소", "수락", "거절",
        "정렬", "새로고침", "지도", "설정", "전화", "알림", "결제", "요금", "실제수익",
        // 화면 아래 탭·버튼 — 배정 화면 주소 줄에 섞여 들어온다(v1.0.28).
        "콜받기", "예약콜", "내정보", "상세보기",
        // 카카오 T 대리 배정 화면의 버튼 문구 — 주소 바로 다음 줄에 와서 출발지로 읽힐 뻔한 것(v1.0.18)
        "바로 길안내", "길안내",
        // 단독배정·추천가 콜 제안 팝업의 버튼 (v1.0.30 `IMG_8957`) — 주소가 아니다.
        "넘기기", "확인", "새로고침", "건너뛰기",
        // 콜 대기 메인 화면 문구 (v1.0.30 `IMG_8956`) — 주소·상태로 읽히면 안 된다.
        "콜찾기종료", "프로단독배정적용중", "단독배정권", "선호도착지", "콜수요지도",
        "나의예약", "콜리스트", "참여가능", "적용중", "남은시간", "자동수락"
    )

    private val BARE_LABELS = setOf(
        "출발", "도착", "출발지", "도착지", "실제 수익", "실제수익", "P", "현금", "카드",
        "확정", "운행", "거리순", "요금순", "추천", "전체", "닫기", "메뉴", "고객",
        "콜받기", "예약콜", "내정보",
        // v1.0.30 — 콜 제안 팝업·대기 화면의 버튼·상태 문구.
        "넘기기", "확인", "새로고침", "건너뛰기", "콜찾기종료", "콜찾기 종료"
    )

    /**
     * @param texts 접근성 서비스가 긁어온 화면 텍스트 조각들
     * @param app 이 화면을 띄운 콜 앱 id (kakao/tmap/colma/logi)
     */
    fun parse(texts: List<String>, app: String, nowMs: Long): ParsedRide? {
        val lines = normalize(texts)
        if (lines.size < 3) return null
        // 예약콜 목록·내역 화면은 콜을 잡은 화면이 아니다(v1.0.28) — 목록을 열어 보기만 해도
        // `프리미엄 → 예약콜 리스트` 같은 가짜 운행이 쌓였다(사용자 제보 2026-12-12).
        if (ScreenLabels.isReservedCallScreen(lines)) return null
        // 배정되지 않은 콜 안내(시간 만료·미배정)는 잡은 콜이 아니다(v1.0.30).
        if (ScreenLabels.isUnassignedNotice(lines)) return null
        val joined = lines.joinToString("\n")
        val compact = joined.replace(" ", "").replace("\u00A0", "")

        val stage = stageOf(lines) ?: return null
        if (OFFER_MARKS.any { compact.contains(it) }) return null
        val fare = findFare(lines) ?: return null
        val payment = paymentOf(compact, joined)
        val commission = RideRules.commissionPct(app, payment)
        val (origin, destination) = routes(lines)
        // v1.0.22 — 출발지·도착지 중 한쪽이라도 없으면 운행일지에 넣지 않는다.
        // 예전에는 라벨만 있는 콜 카드(`출발지` / `도착지` 가 각각 한 줄)에서 출발지를 `도착지` 로 읽어
        // `도착지 → 도착지 ?` 같은 가짜 줄이 쌓였고, 그 줄들의 요금이 매출 합계를 부풀렸다(2026-12-11).
        // 이미 잡은 콜의 단계(운행 시작·운료)는 [stageOf] 가 따로 읽으므로 시각 기록은 그대로 남는다.
        if (origin.isBlank() || destination.isBlank()) return null

        val badges = badgesOf(compact)
        val grade = gradeOf(lines, app)
        val gradeFromScreen = CallGrade.fromScreen(lines, CallApp.fromId(app))
        val fp = fingerprint(app, origin, destination, fare, payment)
        return ParsedRide(
            app = app,
            origin = origin,
            destination = destination,
            fare = fare,
            payment = payment,
            commissionPct = commission,
            badges = badges,
            fp = fp,
            raw = joined.take(400),
            stage = stage,
            grade = grade,
            gradeFromScreen = gradeFromScreen
        )
    }

    /**
     * 화면이 콜 생애주기의 어느 단계인지 — 요금·주소를 못 읽어도 단계만은 알아야
     * 운행 시작·완료 시각을 놓 치지 않는다. 콜 화면이 아니면 null.
     */
    fun stageOf(texts: List<String>): Stage? {
        val lines = normalize(texts)
        if (lines.isEmpty()) return null
        // 예약콜 목록·내역 화면은 콜 생애주기 화면이 아니다 — 늘어선 예약 콜 카드의 `배정 완료` 표시를
        // 배정으로 읽어 목록을 볼 때마다 가짜 운행이 생겼다(v1.0.28).
        if (ScreenLabels.isReservedCallScreen(lines)) return null
        // 배정되지 않은 콜 안내(시간 만료·미배정·다른 기사)는 배정 완료가 아니다(v1.0.30).
        if (ScreenLabels.isUnassignedNotice(lines)) return null
        if (isCompletedScreen(lines)) return Stage.COMPLETED
        val compact = lines.joinToString("\n").replace(" ", "").replace("\u00A0", "")
        if (STARTED_MARKS.any { compact.contains(it.replace(" ", "")) }) return Stage.STARTED
        if (ASSIGNED_MARKS.any { compact.contains(it.replace(" ", "")) }) return Stage.ASSIGNED
        return null
    }

    /** 완료 화면인지 — 버튼·안내문(`밀어서 …`, `…해주세요`)은 완료로 치지 않는다. */
    private fun isCompletedScreen(lines: List<String>): Boolean {
        val compactAll = lines.joinToString("\n").replace(" ", "")
        if (COMPLETED_MARKS.any { compactAll.contains(it.replace(" ", "")) }) return true
        // `도착알림` 단계 화면은 완료가 아니다(v1.0.20 — 카카오 T 대리 4단계: 콜수락→도착알림→운행시작→운행종료).
        // 도착알림을 보낸 뒤 화면에 `도착완료` 가 뜽어도 운행은 시작도 안 한 상태다.
        if (isArrivalNoticeScreen(compactAll)) return false
        for (line in lines) {
            val t = line.replace(" ", "")
            if (!t.contains("도착완료") && !t.contains("도착 완료")) continue
            if (COMPLETED_NOISE.any { t.contains(it) }) continue
            // `도착완료` 만 덩그러니 있는 상태 문구는 완료 화면이다.
            return true
        }
        return false
    }

    /** `도착알림` 단계 화면인가 — 콜을 잡고 출발지에 도착해 알림을 보낸 상태. */
    private fun isArrivalNoticeScreen(compactAll: String): Boolean =
        compactAll.contains("도착알림") || compactAll.contains("고객에게도착") || compactAll.contains("고객도착")

    /** 배정 완료 화면인지 — '배정 완료' 같은 표시가 있어야 한다. */
    fun isAssignedScreen(compact: String): Boolean =
        ASSIGNED_MARKS.any { compact.contains(it.replace(" ", "")) }

    /**
     * 이미 잡은 콜의 진행·종료 화면인가 — 새 수신 콜로 세면 안 되는 화면(v1.0.20).
     *
     * 콜 제안 화면(수락/거절)은 여기에 걸리지 않는다 — 그것은 아직 잡지 않은 콜이므로 수신 콜로 기록해야 한다.
     * 판단은 호출하는 쪽(접근성 서비스)이 `looksLikeOffer` 와 함께 한다.
     */
    fun isRideLifecycleScreen(texts: List<String>): Boolean {
        val compact = texts.joinToString("\n").replace(" ", "").replace("\u00A0", "")
        if (compact.isEmpty()) return false
        // 예약콜 목록 화면도 `새 콜`이 아니다 — 수신 콜로 세지 않는다(v1.0.28).
        if (ScreenLabels.isReservedCallScreen(texts)) return true
        return LIFECYCLE_NOISE.any { compact.contains(it.replace(" ", "")) }
    }

    private fun normalize(texts: List<String>): List<String> {
        val out = ArrayList<String>(texts.size)
        for (raw in texts) {
            val t = raw.replace('\u00A0', ' ').trim()
            if (t.isEmpty() || t.length > 120) continue
            if (out.contains(t)) continue
            out.add(t)
            if (out.size >= 140) break
        }
        return out
    }

    /** `35,200` / `24,000원` 같은 금액. 시간·거리 표기는 걸러진다. */
    private fun amountIn(line: String, minValue: Int = 1000): Int? {
        var best = 0
        for (m in AMOUNT.findAll(line)) {
            val v = m.groupValues[1].replace(",", "").toIntOrNull() ?: continue
            if (v in minValue..300000 && v > best) best = v
        }
        return if (best == 0) null else best
    }

    /**
     * 대리 운행 한 건의 최소 요금 (v1.0.30).
     *
     * 제휴(070) 콜 상세 화면의 전화번호 `070-4888-1234` 에서 `4888` 만 잘려
     * `4,888원` 짜리 가짜 운행이 운행일지에 생겼다(사용자 스크린샷 `IMG_8953` #12).
     * 대리 기본요금은 8,000원 아래로 내려가지 않으므로, 그보다 작은 금액은 운행 요금이 아니다.
     */
    private const val MIN_RIDE_FARE = 8000

    /**
     * 요금은 결제 표시(`카드 | 확정`, `실제 수익`) 바로 옆에 있다.
     * 그 근처에서 못 찾으면 화면에서 가장 큰 금액을 쓴다.
     */
    private fun findFare(lines: List<String>): Int? {
        val anchors = listOf("확정", "실제 수익", "실제수익", "요금", "결제")
        for (i in lines.indices) {
            if (anchors.none { lines[i].contains(it) }) continue
            // 같은 줄에 금액이 붙어 있는 경우: `카드 | 확정 | 41,600 P`
            amountIn(lines[i], MIN_RIDE_FARE)?.let { return it }
            for (j in i + 1..minOf(i + 2, lines.lastIndex)) {
                amountIn(lines[j], MIN_RIDE_FARE)?.let { return it }
            }
        }
        var best = 0
        for (l in lines) amountIn(l, MIN_RIDE_FARE)?.let { if (it > best) best = it }
        return if (best == 0) null else best
    }

    private fun paymentOf(compact: String, joined: String): String {
        if (compact.contains("현금")) return RidePayment.CASH
        if (compact.contains("카드") || joined.contains("| 확정")) return RidePayment.PREPAID
        return RidePayment.PREPAID
    }

    private fun routes(lines: List<String>): Pair<String, String> {
        val labeledOrigin = valueAfterLabel(lines, ORIGIN_LABELS)
        val labeledDest = valueAfterLabel(lines, DEST_LABELS)
        if (labeledOrigin != null && labeledDest != null) {
            return labeledOrigin to labeledDest
        }

        val arrowIndex = lines.indexOfFirst { isArrow(it) }
        val candidates = ArrayList<Pair<Int, String>>()
        for (i in lines.indices) {
            if (isAddressish(lines[i])) candidates.add(i to lines[i].trim())
        }

        if (arrowIndex >= 0) {
            val before = candidates.filter { it.first < arrowIndex }.map { it.second }.takeLast(2)
            val after = candidates.filter { it.first > arrowIndex }.map { it.second }.take(2)
            if (before.isNotEmpty() && after.isNotEmpty()) {
                return joinAddress(before) to joinAddress(after)
            }
        }

        if (labeledOrigin != null || labeledDest != null) {
            return (labeledOrigin ?: "") to (labeledDest ?: "")
        }
        if (candidates.size >= 2) {
            return candidates.first().second to candidates.last().second
        }
        return "" to ""
    }

    private fun joinAddress(parts: List<String>): String {
        val seen = LinkedHashSet<String>()
        for (p in parts) {
            val t = p.trim()
            if (t.isNotEmpty()) seen.add(t)
        }
        return seen.joinToString(" ").take(80)
    }

    private fun isArrow(line: String): Boolean {
        val t = line.trim()
        if (t.isEmpty()) return false
        return ARROWS.any { t == it } || t.startsWith("∨")
    }

    /** 상태·버튼 문구인가 — 주소로 읽으면 안 되는 줄. */
    private fun isStatusNoise(raw: String): Boolean {
        val t = raw.replace(" ", "").replace("\u00A0", "")
        if (t.isEmpty()) return false
        return STATUS_NOISE.any { t.contains(it.replace(" ", "")) }
    }

    /** 주소일 수 있는 줄 — 배정 화면의 버튼·금액·시간 표시를 걸러낸다. */
    private fun isAddressish(raw: String): Boolean {
        val s = raw.trim()
        if (s.length < 2 || s.length > 60) return false
        if (BARE_LABELS.contains(s)) return false
        // 등급 배지(`프리미엄`·`제휴(070)`)와 화면 이름(`예약콜 리스트`)은 주소가 아니다(v1.0.28).
        if (ScreenLabels.isGradeLabel(s) || ScreenLabels.isReservedLabel(s)) return false
        // `도착지`·`바로 길안내`·`도착알림` 처럼 라벨·버튼 문구만 있는 칸은 주소가 아니다(v1.0.22).
        if (RideMerge.isNoiseAddress(s)) return false
        // `도착알림`·`출발지 도착` 같은 상태·버튼 문구는 주소가 아니다.
        if (isStatusNoise(s)) return false
        // '출발지에 도착하시면…' 같은 안내문은 주소가 아니다.
        if (ORIGIN_LABELS.any { s.startsWith(it) } || DEST_LABELS.any { s.startsWith(it) }) return false
        if (hitsUiNoise(s)) return false
        if (TIME_UNIT.containsMatchIn(s)) return false
        if (PRICE.containsMatchIn(s)) return false
        if (AMOUNT.containsMatchIn(s) && !s.contains("로") && !s.contains("길") && !s.contains("동")) return false
        return true
    }

    /**
     * `출발` 라벨 다음 값(같은 줄 나머지 또는 다음 줄).
     *
     * 라벨이 `도착`·`출발` 처럼 상태 문구의 첫 글자와 겹치므로, 라벨 다음 값이
     * `알림`·`완료`·`도착` 같은 상태 낱말이면 주소로 쓰지 않고 건너뛴다(v1.0.20).
     */
    private fun valueAfterLabel(lines: List<String>, labels: List<String>): String? {
        for (i in lines.indices) {
            val raw = lines[i]
            if (isStatusNoise(raw)) continue
            for (label in labels) {
                if (!raw.startsWith(label)) continue
                var rest = raw.substring(label.length).trim()
                if (rest.startsWith("지")) rest = rest.substring(1).trim()
                rest = rest.trim(':', '-', '·', '>', '|', ' ', '\u2026')
                if (rest.length in 2..60 && isUsablePlaceText(rest)) return rest
                val next = lines.getOrNull(i + 1)?.trim()
                if (next != null && next.length in 2..60 && next != label &&
                    isUsablePlaceText(next) && !isArrow(next)
                ) {
                    return next
                }
            }
        }
        return null
    }

    /** 라벨에 딸린 값이 주소로 쓸 만한 글자인가 — 상태 문구·UI 낱말·라벨 자체는 아니다. */
    private fun isUsablePlaceText(text: String): Boolean {
        val t = text.trim()
        if (t.length !in 2..60) return false
        if (BARE_LABELS.contains(t) || t in ORIGIN_LABELS || t in DEST_LABELS) return false
        if (ScreenLabels.isGradeLabel(t) || ScreenLabels.isReservedLabel(t)) return false
        // `도착지 ▼`·`출발지:` 처럼 라벨에 기호만 붙은 칸은 주소가 아니다(v1.0.22 — 예전에
        // `출발지` 다음 줄 `도착지` 를 출발지로 읽어 `도착지 → 도착지 ?` 줄이 생겼다).
        if (RideMerge.isNoiseAddress(t)) return false
        if (isStatusNoise(t)) return false
        if (ORIGIN_LABELS.any { t.startsWith(it) } || DEST_LABELS.any { t.startsWith(it) }) return false
        return !hitsUiNoise(t)
    }

    /**
     * 화면 버튼·상태 문구가 든 줄인가 — 띄어쓰기를 지우고 비교한다(v1.0.30).
     *
     * 콜 대기 화면은 `콜 찾기 종료` 처럼 띄어 써서 찍히지만, 같은 문구가 `콜찾기종료` 로도 온다.
     * 앱마다 띄어쓰기가 달라 둘 다 걸리게 한 곳에서 본다.
     */
    private fun hitsUiNoise(text: String): Boolean {
        val t = text.replace(" ", "").replace("\u00A0", "")
        return UI_NOISE.any { t.contains(it.replace(" ", "")) }
    }

    /**
     * 화면에 적힌 콜 등급 — 판정은 [CallGrade] 한 곳에서만 한다(v1.0.28).
     *
     * 예전에는 이 함수가 `제휴(070)` 를 맨 앞에 보고 `T 전화` 를 제휴로 보지 않아
     * 수신 콜([CallParser])과 다른 등급을 냈다. 이제 두 파서가 같은 규칙을 쓴다.
     */
    fun gradeOf(lines: List<String>, app: String): String =
        CallGrade.of(lines, CallApp.fromId(app)).id

    private fun badgesOf(compact: String): List<String> {
        val out = ArrayList<String>()
        if (compact.contains("무료보험")) out.add("무료보험")
        if (compact.contains("추천가")) out.add("추천가")
        if (compact.contains("귀가지원")) out.add("귀가지원")
        if (compact.contains("프리미엄")) out.add("프리미엄")
        if (compact.contains("프로단독배정") || compact.contains("단독배정")) out.add("프로 단독배정")
        if (compact.contains("배정취소가능")) out.add("배정취소 가능")
        if (compact.contains("콜받도착")) out.add("콜받도착")
        // 제휴·법인 같은 등급 글자가 화면에 있으면 배지로도 남긴다(알림·목록에서 바로 보이게).
        if (compact.contains("제휴")) out.add("제휴")
        if (compact.contains("법인")) out.add("법인")
        if (compact.contains("저단가") || compact.contains("칼질")) out.add("저단가")
        return out
    }

    private fun fingerprint(
        app: String,
        origin: String,
        destination: String,
        fare: Int,
        payment: String
    ): String = Integer.toHexString(
        (app + "|" + origin + "|" + destination + "|" + fare + "|" + payment).hashCode()
    )

    /**
     * 앱 패키지 → 콜 앱 id (서비스·테스트가 같이 쓴다).
     *
     * 판정은 [CallApp.ofPackage] 한 곳에서만 한다 — 카카오 대리 패키지가 `com.kakao.wheel.driver` 로
     * 갈라져 있어서(v1.0.14) 두 곳에 따로 적으면 또 어긋난다.
     */
    fun appForPackage(pkg: String): String =
        CallApp.ofPackage(pkg)?.id ?: CallApp.KAKAO.id
}
