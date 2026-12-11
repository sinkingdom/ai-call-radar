package com.aicallradar.app.parse

import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.CallType
import com.aicallradar.app.data.ScreenLabels

/**
 * 기사 앱 화면에서 긁어온 텍스트 조각들을 콜 1건으로 해석한다.
 * 화면을 읽기만 하며 아무 것도 누르지 않는다.
 *
 * 등급은 **앱마다 다르게** 나눈다.
 *  - 카카오T : 귀가지원 → 프리미엄 → 추천가 → 일반 → 저단가 → 제휴(070) 순서로 먼저 걸리는 등급(v1.0.19)
 *  - 티맵    : `제휴`·`오픈콜` 키워드가 있으면 제휴, 그 밖의 티맵 콜은 티맵콜
 *  - 로지·콜마너 : `법인`·`법인콜` 키워드가 있으면 법인, 그 밖은 일반
 *
 * 요금은 `원`·`P` 표기와 함께 로지·콜마너의 `20K`·`35k`(1K = 1,000원) 표기도 읽는다.
 * 카카오T 처럼 금액 옆 `P` 가 글자가 아닌 노란 원형 이미지인 화면은 `41,600` 처럼 쉼표만 있는
 * 숫자를 요금으로 읽는다(결제 표시 `확정`·`실제 수익`에 붙은 금액을 먼저 본다).
 * 다만 `12km` 같은 거리 표기나 `15분` 같은 시간 표기는 요금으로 읽지 않는다.
 */
object CallParser {

    private val fareWon = Regex("""([0-9][0-9,]{3,8})\s*원""")
    private val farePoint = Regex("""([0-9][0-9,]{3,8})\s*[pP](?![a-zA-Z])""")

    /**
     * `20K` · `35k` → 20,000원 · 35,000원 (1K = 1,000원).
     *
     * 앞뒤가 글자·숫자면 읽지 않아 `12km`(거리), `abc35k` 같은 표기에 걸리지 않는다.
     * K 뒤에 영문자가 오는 `km`도 제외된다.
     */
    private val fareK = Regex("""(?<![a-zA-Z0-9])(\d{1,3})\s*[kK](?![a-zA-Z])""")
    private val phone070 = Regex("""(^|[^0-9])0?70[\s\-)]?\d{3,4}[\s\-]?\d{4}""")

    /**
     * 쉼표만 있는 금액 — `41,600` · `18,400`.
     *
     * 카카오T 기사 앱은 금액 옆 `P` 를 노란 원형 이미지로 그려서 글자(`P`)가 화면 텍스트에 없다.
     * 그래서 `원`·`P`·`K` 표기로는 실제 콜의 요금을 하나도 못 찾는다. 앞뒤가 숫자·쉼표면 읽지 않아
     * `1,024m` 같은 거리 조각의 일부를 금액으로 잘라 읽는 일은 없다.
     */
    private val fareComma = Regex("""(?<![0-9,])([1-9]\d{0,2}(?:,\d{3})+)(?![0-9,])""")

    /** 요금이 붙어 있는 자리 — 결제 표시와 금액 라벨. */
    private val FARE_ANCHORS = listOf("확정", "실제 수익", "실제수익", "요금", "결제")

    private val ORIGIN_LABELS = listOf("출발지", "출발", "픽업", "승차지")
    private val DEST_LABELS = listOf("도착지", "도착", "하차지", "목적지")

    /**
     * 화면의 버튼·상태 문구 — 주소가 아니다(v1.0.18).
     *
     * 카카오 T 대리는 `출발지` 라벨 바로 다음 줄에 `바로 길안내` 버튼이, `도착지` 다음에
     * `도착지 확인 중` 같은 상태 문구가 와서 그대로 출발지·도착지로 읽혔다(2026-12-10 캡처).
     */
    private val UI_NOISE = listOf(
        "바로 길안내", "길안내", "확인 중", "확인중", "수집 대기", "동 수집", "수집중", "수집 중",
        "계산 중", "계산중", "대기 중", "대기중", "내 반경", "반경 내", "지도 보기", "더 보기",
        // 화면 아래 탭·버튼 — 콜 카드 주소 줄에 섞여 들어온다(v1.0.28).
        "콜받기", "예약콜", "내정보", "상세보기", "취소",
        // 배지 줄이 출발지로 읽히던 것 — `프로 단독배정 적용중`(2026-12-10 IMG_8912).
        // 배지 수집(collectBadges)은 원문을 보므로 그대로 남는다.
        "프로 단독배정 적용중", "프로 단독배정", "단독배정 적용중", "단독배정",
        // 단독배정·추천가 콜 제안 팝업의 버튼 (v1.0.30 `IMG_8957`) — 주소가 아니다.
        "넘기기", "새로고침", "건너뛰기", "확인",
        // 콜 대기 메인 화면 문구 (v1.0.30 `IMG_8956`) — 주소·상태로 읽히면 안 된다.
        "콜 찾기 종료", "콜찾기종료", "귀가지원콜", "단독배정권", "선호도착지", "콜 수요 지도",
        "나의 예약", "콜 리스트", "참여가능", "적용 중", "남은시간", "자동수락"
    )

    /** `내 반경 500m · 중랑구 묵동` 처럼 화면 머리말이 붙은 주소에서 머리말을 뗀다. */
    private val ZONE_PREFIX = Regex("""^내\s*반경\s*[\d.,]+\s*(?:m|km)?\s*[·•,\-]?\s*""")

    /** `내위치 : 서울 중랑구 중화동 50-3` 처럼 앞에 붙는 현위치 머리말을 뗀다(v1.0.19). */
    private val MY_LOC_PREFIX = Regex("""^내\s*위치\s*[:：]?\s*""")

    /**
     * 이미 잡았거나 끝난 콜의 화면 — **새 수신 콜이 아니다**(v1.0.20).
     *
     * `운행종료` 확인 팝업·정산·결제 완료 화면에는 요금·주소가 그대로 남아 있어서, 새 콜로 읽히면
     * 마지막에 운행종료를 누를 때마다 수신 콜이 한 건씩 더 쌓인다(사용자 제보).
     * 콜을 잡는 화면에는 나오지 않는 문구만 넣는다 — 뒤에 깔린 다른 화면 글자에 걸려 진짜 콜을 놓치지 않게.
     */
    private val FINISHED_SCREEN_NOISE = listOf(
        "운행종료", "운행 종료", "운행완료", "운행 완료", "정산완료", "정산 완료", "정산내역", "정산 내역",
        "도착알림", "도착 알림", "고객에게 도착", "고객 도착",
        // 잠은 콜의 상세 화면 — 로지는 `상세배차정보`·`배차취소`가 늘 떠 있다(v1.0.20).
        // `배차취소`는 새 콜 목록에도 붙을 수 있어 여기서 막지 않는다 — 접근성 서비스가 콜 제안 여부를 먼저 본다.
        "상세배차정보", "상세 배차정보"
    )

    /** `약 32분 운행` · `약 87분 운행` 의 운행 시간(분). `도보 678m(약13분)` 같은 도보·픽업 시간은 읽지 않는다. */
    private val etaRun = Regex("""(?:(\d{1,2})\s*시간\s*)?(\d{1,3})\s*분\s*운행""")

    data class Parsed(
        val origin: String,
        val destination: String,
        val fare: Int,
        val isCash: Boolean,
        val netFare: Int,
        val type: CallType,
        val badges: List<String>,
        val fp: String,
        /** "P"(선결제) 또는 "현금" */
        val paymentType: String,
        /** 서버·알림에 쓰는 짧은 한글 라벨: 제휴·저단가·일반·추천가·프리미엄·귀가지원·티맵콜·법인 */
        val callTypeLabel: String,
        /** 이 화면을 낸 기사 앱 — 패키지로 알 수 없으면 화면 글자로 가린다. */
        val app: CallApp = CallApp.KAKAO,
        /** 콜 카드의 `약 32분 운행` — 화면에 없으면 null. */
        val etaMin: Int? = null
    )

    /**
     * @param app 화면을 낸 기사 앱. null 이면 화면 글자에서 가린다.
     */
    fun parse(texts: List<String>, app: CallApp? = null): Parsed? {
        val lines = ArrayList<String>(texts.size)
        for (raw in texts) {
            val t = raw.replace('\u00A0', ' ').trim()
            if (t.isEmpty() || t.length > 120) continue
            if (lines.contains(t)) continue
            lines.add(t)
            if (lines.size >= 160) break
        }
        if (lines.isEmpty()) return null
        // 예약콜 목록·내역 화면은 새 콜이 아니다 — 예약된 콜 카드를 훑어보기만 해도 수신 콜이 쌓이던 것(v1.0.28).
        // 다만 그 화면 위로 새 콜 제안(수락/거절)이 떠 있으면 그 콜은 진짜 콜이므로 읽는다.
        if (ScreenLabels.isReservedCallScreen(lines) && !ScreenLabels.looksLikeLiveOffer(lines)) return null
        val joined = lines.joinToString("\n")

        val fare = findFare(joined) ?: return null
        if (!looksLikeCall(joined) && !ScreenLabels.looksLikeStrictOffer(lines)) return null
        // 운행종료·정산·도착알림 화면은 이미 잡은 콜이다 — 새 수신 콜로 만들지 않는다(v1.0.20).
        if (isFinishedScreen(joined)) return null

        val callApp = app ?: detectApp(joined)
        val cash = isCashPayment(lines, joined)
        val addresses = guessAddresses(lines)
        val origin = cleanPlace(findValue(lines, ORIGIN_LABELS) ?: addresses.getOrNull(0))
        val destination = cleanPlace(findValue(lines, DEST_LABELS) ?: addresses.getOrNull(1))
        // 반쪽짜리 로딩 화면(`19:18:54 — → —`)은 새 수신 콜로 세지 않는다 — 주소가 하나도 없기 때문이다.
        if (origin.isEmpty() && destination.isEmpty()) return null
        val type = classify(lines, callApp)
        val badges = collectBadges(joined, callApp)
        val net = if (cash) (fare * 0.8).toInt() else fare
        val fp = Integer.toHexString((origin + "|" + destination + "|" + fare + "|" + type.id).hashCode())
        val paymentType = if (cash) "현금" else "P"
        return Parsed(
            origin = origin,
            destination = destination,
            fare = fare,
            isCash = cash,
            netFare = net,
            type = type,
            badges = badges,
            fp = fp,
            paymentType = paymentType,
            callTypeLabel = type.short,
            app = callApp,
            etaMin = etaOf(joined)
        )
    }

    /**
     * 화면 글자에서 `약 32분 운행` · `T 전화 | 약 87분 운행` 같은 **운행 시간**만 꺼낸다.
     *
     * `운행` 앞의 분(分)만 운행 시간이다 — `도보 678m(약13분 )` 같은 도보·픽업 시간,
     * `약 18분` 대기 시간은 뒤에 `운행`이 없어 읽지 않는다. `1시간 27분 운행`도 87분으로 환산한다.
     */
    fun etaOf(text: String): Int? {
        for (m in etaRun.findAll(text)) {
            val h = m.groupValues[1].toIntOrNull() ?: 0
            val min = m.groupValues[2].toIntOrNull() ?: continue
            val total = h * 60 + min
            if (total in 1..600) return total
        }
        return null
    }

    /** 원 → K → P → 쉼표 금액 순서로 읽는다. `원` 표기가 있으면 그걸 먼저 믿는다. */
    private fun findFare(joined: String): Int? {
        var best = 0
        for (m in fareWon.findAll(joined)) {
            val v = m.groupValues[1].replace(",", "").toIntOrNull() ?: continue
            if (v in 1000..300000 && v > best) best = v
        }
        if (best == 0) {
            for (m in fareK.findAll(joined)) {
                val k = m.groupValues[1].toIntOrNull() ?: continue
                if (k !in 1..300) continue
                val v = k * 1000
                if (v > best) best = v
            }
        }
        if (best == 0) {
            for (m in farePoint.findAll(joined)) {
                val v = m.groupValues[1].replace(",", "").toIntOrNull() ?: continue
                if (v in 1000..300000 && v > best) best = v
            }
        }
        if (best == 0) commaFare(joined)?.let { best = it }
        return if (best == 0) null else best
    }

    /**
     * 표기 없는 쉼표 금액(카카오T `41,600`) — 결제 표시 옆 금액을 먼저 보고,
     * 없으면 화면에서 가장 큰 금액을 쓴다.
     *
     * 콜 팝업 뒤로 콜 목록이 비쳐 `20,000` 이 함께 잡히는 화면이 있다. 목록 금액을
     * 요금으로 읽지 않도록 `카드 | 확정` 같은 표시 바로 뒤(같은 줄 ~ 두 줄 아래)를 먼저 본다.
     */
    private fun commaFare(joined: String): Int? {
        val lines = joined.split('\n')
        for (i in lines.indices) {
            if (FARE_ANCHORS.none { lines[i].contains(it) }) continue
            commaAmount(lines[i])?.let { return it }
            for (j in i + 1..minOf(i + 2, lines.lastIndex)) {
                commaAmount(lines[j])?.let { return it }
            }
        }
        var best = 0
        for (line in lines) commaAmount(line)?.let { if (it > best) best = it }
        return if (best == 0) null else best
    }

    /** 한 줄 안의 쉼표 금액 중 가장 큰 값(5,000원 ~ 500,000원). 없으면 null. */
    private fun commaAmount(line: String): Int? {
        var best = 0
        for (m in fareComma.findAll(line)) {
            val v = m.groupValues[1].replace(",", "").toIntOrNull() ?: continue
            if (v in 5000..500000 && v > best) best = v
        }
        return if (best == 0) null else best
    }

    /**
     * 현금 콜인가 — 결제 표시가 붙은 줄(또는 요금 줄)의 `현금`·`카드`를 먼저 본다.
     * 콜 팝업 뒤로 목록이 비쳐 다른 콜의 `현금` 이 같이 잡혀도, 팝업이 카드면 카드다.
     */
    private fun isCashPayment(lines: List<String>, joined: String): Boolean {
        for (i in lines.indices) {
            if (FARE_ANCHORS.none { lines[i].contains(it) }) continue
            for (j in i..minOf(i + 2, lines.lastIndex)) {
                val row = lines[j]
                if (row.contains("현금")) return true
                if (row.contains("카드")) return false
            }
        }
        return joined.contains("현금")
    }

    private fun looksLikeCall(joined: String): Boolean =
        joined.contains("콜") || joined.contains("배차") || joined.contains("호출") ||
            joined.contains("픽업") || joined.contains("출발") || joined.contains("도착")

    /** 운행종료·정산·도착알림 같은 '이미 잡은 콜' 화면인가. */
    private fun isFinishedScreen(joined: String): Boolean {
        val t = joined.replace(" ", "").replace("\u00A0", "")
        if (t.isEmpty()) return false
        return FINISHED_SCREEN_NOISE.any { t.contains(it.replace(" ", "")) }
    }

    /** 패키지를 모를 때 화면 글자로 기사 앱을 가린다. */
    private fun detectApp(joined: String): CallApp = when {
        joined.contains("콜마너") || joined.contains("콜마나") -> CallApp.COLMA
        joined.contains("로지") -> CallApp.LOGI
        joined.contains("티맵") || joined.contains("T map") || joined.contains("tmap") -> CallApp.TMAP
        else -> CallApp.KAKAO
    }

    /** "출발지" 라벨 다음 줄(또는 같은 줄)의 주소를 꺼낸다 — 버튼·상태 문구는 건너뛴다. */
    private fun findValue(lines: List<String>, labels: List<String>): String? {
        for (i in lines.indices) {
            val raw = lines[i]
            for (label in labels) {
                if (!raw.startsWith(label)) continue
                var rest = raw.substring(label.length).trim()
                if (rest.startsWith("지")) rest = rest.substring(1).trim()
                rest = rest.trim(':', '-', '·', '>', '|', ' ', '\u2026')
                rest = stripZonePrefix(rest)
                if (isValueCandidate(rest)) return rest
                // 라벨 다음 `바로 길안내` 같은 버튼 한두 줄을 건너뛰고 주소를 찾는다.
                for (j in i + 1..minOf(i + 3, lines.lastIndex)) {
                    val cand = stripZonePrefix(lines[j].trim())
                    if (cand.isEmpty()) continue
                    if (isLabel(cand)) break   // 다른 라벨이 먼저 나오면 이 라벨의 값은 없다
                    if (!isValueCandidate(cand)) continue
                    return joinShortDong(cand, lines.getOrNull(j + 1))
                }
            }
        }
        return null
    }

    /** `묵동` + `아름드리치과의원` 처럼 두 줄로 나뉜 주소를 잇는다. */
    private fun joinShortDong(value: String, next: String?): String {
        val n = stripZonePrefix(next?.trim() ?: "")
        if (value.length > 4 || !value.endsWith("동")) return value
        if (!looksLikePlaceName(n)) return value
        return "$value $n"
    }

    /** 주소 다음에 올 만한 지명인가 — 금액·표머리·버튼 문구가 아닌 2~40자. */
    private fun looksLikePlaceName(s: String): Boolean {
        val t = s.trim()
        if (t.length !in 2..40) return false
        if (t.any { it.isDigit() }) return false
        if (isLabelLine(t) || isNoiseLine(t)) return false
        if (ScreenLabels.isGradeLabel(t) || ScreenLabels.isReservedLabel(t)) return false
        return !t.contains("확정") && !t.contains("콜") && !t.contains("분") &&
            !t.contains("km") && !t.contains("수익")
    }

    /** `18,600` 같은 금액 줄은 주소가 아니다 */
    private fun isValueCandidate(t: String): Boolean {
        if (t.length !in 2..60) return false
        if (isLabel(t) || isLabelLine(t) || isNoiseLine(t)) return false
        // 등급 배지(`프리미엄`·`제휴(070)`)와 화면 이름(`예약콜 리스트`)은 주소가 아니다(v1.0.28).
        if (ScreenLabels.isGradeLabel(t) || ScreenLabels.isReservedLabel(t)) return false
        if (t.contains("확정") || t.contains("|") || t.contains("수익")) return false
        if (DISTANCE_OR_TIME.containsMatchIn(t)) return false   // `541m` · `도보 926m(약18분)`
        return commaAmount(t) == null   // `18,600` 같은 금액 줄은 주소가 아니다
    }

    /** `541m` · `약 36분 운행` 같은 거리·시간 표기. */
    private val DISTANCE_OR_TIME = Regex("""\d+\s*(?:km|m|분|초|시간)""")

    /** `출발`·`도착지` 같은 라벨 그 자체. */
    private fun isLabel(s: String): Boolean =
        (ORIGIN_LABELS + DEST_LABELS).any { s == it || s == it + "지" }

    /**
     * 주소가 아니라 화면의 라벨·표머리인 줄 — `카드 | 확정` 위의 `출발지`·`도착지`·`실제수익` 같은
     * 표머리를 주소로 읽으면 알림이 "도착지 → 실제수익" 처럼 된다.
     */
    private fun isLabelLine(s: String): Boolean {
        val t = s.trim()
        if (t.isEmpty()) return true
        if ((ORIGIN_LABELS + DEST_LABELS).any { t == it || t == it + "지" }) return true
        return t == "실제 수익" || t == "실제수익" || t == "실제" || t == "수익"
    }

    /** 버튼·상태 문구인 줄 — 주소 후보에서 뺀다. */
    private fun isNoiseLine(s: String): Boolean {
        val t = s.replace(" ", "").replace("\u00A0", "")
        if (t.isEmpty()) return true
        return UI_NOISE.any { t.contains(it.replace(" ", "")) }
    }

    /** 화면 머리말(`내 반경 500m · ` · `내위치 : `)을 뗀 주소. 뗀 값이 비면 원문 그대로. */
    private fun stripZonePrefix(s: String): String {
        if (s.isEmpty()) return s
        var out = s.replace(ZONE_PREFIX, "").trim()
        out = out.replace(MY_LOC_PREFIX, "").trim()
        return if (out.isEmpty()) s else out
    }

    /** `—`·`-` 처럼 주소 자리를 채우지 않은 표시는 빈 값으로 본다. */
    private fun cleanPlace(value: String?): String {
        val t = (value ?: "").trim().trim('·', ' ', '-', '—', '–', '>', '|', '\u2026', '.')
        return if (t.isEmpty() || t == "—") "" else t
    }

    /** `∨`·`⌄` 같은 화살표 — 콜 카드에서 출발지와 도착지를 나누는 줄. */
    private val ARROWS = listOf("∨", "⌄", "▼", "▽", "﹀", "ᐯ", "V", "v", "↓")

    /**
     * 콜 카드의 주소 두 곳 — 출발지·도착지 순서.
     *
     * 카드가 `신사동` / `희스토리` / `⌄` / `경기 안산 단원구 성곡동` / `힐스테이트…` 처럼
     * 화살표로 나뉘어 찍히면, 그 화살표 앞뒤의 **가까운 두 줄씩**을 이어 읽는다(v1.0.30 `IMG_8957`).
     * 예전처럼 화면 위에서부터 지역 이름이 듬은 줄을 집으면, 지도 위의 현재 위치 머리말
     * (`서울 강남구 신사동 629-34`)을 출발지로, 카드의 `신사동` 을 도착지로 잘못 읽는다.
     */
    private fun guessAddresses(lines: List<String>): List<String> {
        val arrow = lines.indexOfFirst { isArrow(it) }
        if (arrow >= 0) {
            val before = ArrayList<String>()
            for (i in arrow - 1 downTo 0) {
                val t = cardLine(lines[i]) ?: continue
                before.add(0, t)
                if (before.size >= 2) break
            }
            val after = ArrayList<String>()
            for (i in arrow + 1..lines.lastIndex) {
                val t = cardLine(lines[i]) ?: continue
                after.add(t)
                if (after.size >= 2) break
            }
            if (before.isNotEmpty() && after.isNotEmpty()) {
                return listOf(before.joinToString(" "), after.joinToString(" "))
            }
        }
        val out = ArrayList<String>()
        for (raw in lines) {
            val l = stripZonePrefix(raw)
            if (l.length !in 4..48) continue
            if (isNoiseLine(l)) continue
            if (ScreenLabels.isGradeLabel(l) || ScreenLabels.isReservedLabel(l)) continue
            if (l.contains("원") || l.contains("콜") || l.contains("분")) continue
            val region = l.contains("구 ") || l.contains("동 ") || l.endsWith("동") ||
                l.contains("로 ") || l.contains("길 ") || l.contains("대로") || l.contains("읍") || l.contains("면")
            if (region) out.add(l)
            if (out.size >= 2) break
        }
        return out
    }

    /** 화살표 옆에서 주소로 쓸 만한 줄인가 — 아니면 null. */
    private fun cardLine(raw: String): String? {
        val t = stripZonePrefix(raw.trim())
        if (t.length !in 2..48) return null
        if (isArrow(t)) return null
        if (isLabel(t) || isLabelLine(t) || isNoiseLine(t)) return null
        if (ScreenLabels.isGradeLabel(t) || ScreenLabels.isReservedLabel(t)) return null
        if (t.contains("|") || t.contains("확정") || t.contains("수익")) return null
        if (DISTANCE_OR_TIME.containsMatchIn(t)) return null
        if (commaAmount(t) != null) return null
        return t
    }

    private fun isArrow(line: String): Boolean {
        val t = line.trim()
        return t.isNotEmpty() && ARROWS.any { t == it }
    }

    /**
     * 콜 등급 — 판정은 [CallGrade] 한 곳에서만 한다(v1.0.28).
     *
     * v1.0.27 까지는 이 파일과 [RideParser] 가 서로 다른 규칙을 들고 있어 같은 콜이 수신 콜과
     * 운행일지에서 다른 등급으로 남았다. 이제 두 파서가 같은 함수를 쓴다.
     */
    private fun classify(lines: List<String>, app: CallApp): CallType =
        CallGrade.of(lines, app)

    private fun collectBadges(joined: String, app: CallApp): List<String> {
        val out = ArrayList<String>()
        if (joined.contains("추천가")) out.add("추천가")
        if (joined.contains("귀가지원")) out.add("귀가지원 콜")
        if (joined.contains("단독배정") || joined.contains("프로 단독")) out.add("프로 단독배정")
        if (joined.contains("배정취소") || joined.contains("배정 취소") || joined.contains("취소 가능")) {
            out.add("배정취소 가능")
        }
        if (joined.contains("무료보험") || joined.contains("무료 보험")) out.add("무료보험")
        when (app) {
            CallApp.TMAP -> {
                if (joined.contains("제휴")) out.add("제휴")
                if (joined.contains("오픈콜") || joined.contains("오픈 콜")) out.add("오픈콜")
            }
            CallApp.LOGI, CallApp.COLMA -> if (joined.contains("법인")) out.add("법인")
            CallApp.KAKAO -> if (phone070.containsMatchIn(joined) || joined.contains("제휴") ||
                joined.replace(" ", "").contains("T전화")
            ) {
                out.add("제휴(070)")
            }
        }
        return out
    }
}
