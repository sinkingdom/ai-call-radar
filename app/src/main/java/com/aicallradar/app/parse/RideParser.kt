package com.aicallradar.app.parse

import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.RidePayment
import com.aicallradar.app.data.RideRules

/**
 * 기사 앱의 **배정 완료(수락된) 화면**을 읽어 운행일지 한 건으로 해석한다.
 *
 * 화면을 읽기만 하고 아무 것도 누르지 않는다(자동 수락·제스처 없음).
 * 콜 제안 팝업(수락/거절 버튼이 있는 화면)은 아직 잡지 않은 콜이므로 일지에 넣지 않는다.
 */
object RideParser {

    data class ParsedRide(
        val app: String,
        val origin: String,
        val destination: String,
        val fare: Int,
        val payment: String,
        val commissionPct: Int,
        val badges: List<String>,
        val fp: String,
        val raw: String
    )

    private val AMOUNT = Regex("""(?<![\d,])(\d{1,3}(?:,\d{3})+|\d{4,6})(?![\d,])""")
    private val TIME_UNIT = Regex("""\d+\s*(초|분|시간|km|m)\b""")
    private val PRICE = Regex("""\d[\d,]{3,}\s*(원|P)""")

    /** 배정 완료 화면에만 나오는 표시들 — 하나라도 있으면 '잡은 콜'로 본다. */
    private val ASSIGNED_MARKS = listOf("배정완료", "운행중", "운행시작", "탑승완료", "픽업완료", "도착완료")

    /** 아직 잡지 않은 콜 제안 화면(수락/거절) — 일지에 넣으면 안 된다. */
    private val OFFER_MARKS = listOf("거절", "자동수락")

    private val ORIGIN_LABELS = listOf("출발지", "출발", "픽업", "승차지")
    private val DEST_LABELS = listOf("도착지", "도착", "하차지", "목적지")

    private val ARROWS = listOf("∨", "⌄", "▼", "▽", "﹀", "ᐯ", "V", "v", "↓")

    private val UI_NOISE = listOf(
        "배정", "메뉴", "고객", "운영센터", "상황실", "메모", "길찾기", "위치정보",
        "무료보험", "무료 보험", "카드", "확정", "잔여", "취소", "수락", "거절",
        "정렬", "새로고침", "지도", "설정", "전화", "알림", "결제", "요금", "실제수익"
    )

    private val BARE_LABELS = setOf(
        "출발", "도착", "출발지", "도착지", "실제 수익", "실제수익", "P", "현금", "카드",
        "확정", "운행", "거리순", "요금순", "추천", "전체", "닫기", "메뉴", "고객"
    )

    /**
     * @param texts 접근성 서비스가 긁어온 화면 텍스트 조각들
     * @param app 이 화면을 띄운 콜 앱 id (kakao/tmap/colma/logi)
     */
    fun parse(texts: List<String>, app: String, nowMs: Long): ParsedRide? {
        val lines = normalize(texts)
        if (lines.size < 3) return null
        val joined = lines.joinToString("\n")
        val compact = joined.replace(" ", "").replace("\u00A0", "")

        if (!isAssignedScreen(compact)) return null
        if (OFFER_MARKS.any { compact.contains(it) }) return null

        val fare = findFare(lines) ?: return null
        val payment = paymentOf(compact, joined)
        val commission = RideRules.commissionPct(app, payment)
        val (origin, destination) = routes(lines)
        if (origin.isBlank() && destination.isBlank()) return null

        val badges = badgesOf(compact)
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
            raw = joined.take(400)
        )
    }

    /** 배정 완료 화면인지 — '배정 완료' 같은 표시가 있어야 한다. */
    fun isAssignedScreen(compact: String): Boolean = ASSIGNED_MARKS.any { compact.contains(it) }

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
    private fun amountIn(line: String): Int? {
        var best = 0
        for (m in AMOUNT.findAll(line)) {
            val v = m.groupValues[1].replace(",", "").toIntOrNull() ?: continue
            if (v in 1000..300000 && v > best) best = v
        }
        return if (best == 0) null else best
    }

    /**
     * 요금은 결제 표시(`카드 | 확정`, `실제 수익`) 바로 옆에 있다.
     * 그 근처에서 못 찾으면 화면에서 가장 큰 금액을 쓴다.
     */
    private fun findFare(lines: List<String>): Int? {
        val anchors = listOf("확정", "실제 수익", "실제수익", "요금", "결제")
        for (i in lines.indices) {
            if (anchors.none { lines[i].contains(it) }) continue
            // 같은 줄에 금액이 붙어 있는 경우: `카드 | 확정 | 41,600 P`
            amountIn(lines[i])?.let { return it }
            for (j in i + 1..minOf(i + 2, lines.lastIndex)) {
                amountIn(lines[j])?.let { return it }
            }
        }
        var best = 0
        for (l in lines) amountIn(l)?.let { if (it > best) best = it }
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

    /** 주소일 수 있는 줄 — 배정 화면의 버튼·금액·시간 표시를 걸러낸다. */
    private fun isAddressish(raw: String): Boolean {
        val s = raw.trim()
        if (s.length < 2 || s.length > 60) return false
        if (BARE_LABELS.contains(s)) return false
        // '출발지에 도착하시면…' 같은 안내문은 주소가 아니다.
        if (ORIGIN_LABELS.any { s.startsWith(it) } || DEST_LABELS.any { s.startsWith(it) }) return false
        if (UI_NOISE.any { s.contains(it) }) return false
        if (TIME_UNIT.containsMatchIn(s)) return false
        if (PRICE.containsMatchIn(s)) return false
        if (AMOUNT.containsMatchIn(s) && !s.contains("로") && !s.contains("길") && !s.contains("동")) return false
        return true
    }

    /** `출발` 라벨 다음 값(같은 줄 나머지 또는 다음 줄). */
    private fun valueAfterLabel(lines: List<String>, labels: List<String>): String? {
        for (i in lines.indices) {
            val raw = lines[i]
            for (label in labels) {
                if (!raw.startsWith(label)) continue
                var rest = raw.substring(label.length).trim()
                if (rest.startsWith("지")) rest = rest.substring(1).trim()
                rest = rest.trim(':', '-', '·', '>', '|', ' ', '\u2026')
                if (rest.length in 2..60 && !UI_NOISE.any { rest.contains(it) }) return rest
                val next = lines.getOrNull(i + 1)?.trim()
                if (next != null && next.length in 2..60 && next != label &&
                    !UI_NOISE.any { next.contains(it) } && !isArrow(next)
                ) {
                    return next
                }
            }
        }
        return null
    }

    private fun badgesOf(compact: String): List<String> {
        val out = ArrayList<String>()
        if (compact.contains("무료보험")) out.add("무료보험")
        if (compact.contains("추천가")) out.add("추천가")
        if (compact.contains("귀가지원")) out.add("귀가지원")
        if (compact.contains("프리미엄")) out.add("프리미엄")
        if (compact.contains("프로단독배정") || compact.contains("단독배정")) out.add("프로 단독배정")
        if (compact.contains("배정취소가능")) out.add("배정취소 가능")
        if (compact.contains("콜받도착")) out.add("콜받도착")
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

    /** 앱 패키지 → 콜 앱 id (서비스·테스트가 같이 쓴다). */
    fun appForPackage(pkg: String): String {
        val p = pkg.lowercase()
        return when {
            p.contains("kakao") -> CallApp.KAKAO.id
            p.contains("tmap") -> CallApp.TMAP.id
            p.contains("colma") || p.contains("callman") -> CallApp.COLMA.id
            p.contains("logi") || p.contains("roji") -> CallApp.LOGI.id
            else -> CallApp.KAKAO.id
        }
    }
}
