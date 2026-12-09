package com.aicallradar.app.parse

import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.CallType

/**
 * 기사 앱 화면에서 긁어온 텍스트 조각들을 콜 1건으로 해석한다.
 * 화면을 읽기만 하며 아무 것도 누르지 않는다.
 *
 * 등급은 **앱마다 다르게** 나눈다.
 *  - 카카오T : 제휴(070)·저단가·일반·추천가·프리미엄·귀가지원 (기존 그대로)
 *  - 티맵    : `제휴`·`오픈콜` 키워드가 있으면 제휴, 그 밖의 티맵 콜은 티맵콜
 *  - 로지·콜마너 : `법인`·`법인콜` 키워드가 있으면 법인, 그 밖은 일반
 *
 * 요금은 `원`·`P` 표기와 함께 로지·콜마너의 `20K`·`35k`(1K = 1,000원) 표기도 읽는다.
 * 다만 `12km` 같은 거리 표기는 요금으로 읽지 않는다.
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

    private val ORIGIN_LABELS = listOf("출발지", "출발", "픽업", "승차지")
    private val DEST_LABELS = listOf("도착지", "도착", "하차지", "목적지")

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
        val app: CallApp = CallApp.KAKAO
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
        val joined = lines.joinToString("\n")

        val fare = findFare(joined) ?: return null
        if (!looksLikeCall(joined)) return null

        val callApp = app ?: detectApp(joined)
        val cash = joined.contains("현금")
        val addresses = guessAddresses(lines)
        val origin = findValue(lines, ORIGIN_LABELS) ?: addresses.getOrNull(0) ?: ""
        val destination = findValue(lines, DEST_LABELS) ?: addresses.getOrNull(1) ?: ""
        val type = classify(joined, callApp)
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
            app = callApp
        )
    }

    /** 원 → K → P 순서로 읽는다. `원` 표기가 있으면 그걸 먼저 믿는다. */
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
        return if (best == 0) null else best
    }

    private fun looksLikeCall(joined: String): Boolean =
        joined.contains("콜") || joined.contains("배차") || joined.contains("호출") ||
            joined.contains("픽업") || joined.contains("출발") || joined.contains("도착")

    /** 패키지를 모를 때 화면 글자로 기사 앱을 가린다. */
    private fun detectApp(joined: String): CallApp = when {
        joined.contains("콜마너") || joined.contains("콜마나") -> CallApp.COLMA
        joined.contains("로지") -> CallApp.LOGI
        joined.contains("티맵") || joined.contains("T map") || joined.contains("tmap") -> CallApp.TMAP
        else -> CallApp.KAKAO
    }

    /** "출발지" 라벨 다음 줄 또는 같은 줄의 주소를 꺼낸다. */
    private fun findValue(lines: List<String>, labels: List<String>): String? {
        for (i in lines.indices) {
            val raw = lines[i]
            for (label in labels) {
                if (!raw.startsWith(label)) continue
                var rest = raw.substring(label.length).trim()
                if (rest.startsWith("지")) rest = rest.substring(1).trim()
                rest = rest.trim(':', '-', '·', '>', '|', ' ', '\u2026')
                if (rest.length >= 2 && rest.length <= 60) return rest
                val next = lines.getOrNull(i + 1)?.trim()
                if (next != null && next.length in 2..60 && next != label) return next
            }
        }
        return null
    }

    private fun guessAddresses(lines: List<String>): List<String> {
        val out = ArrayList<String>()
        for (l in lines) {
            if (l.length !in 4..48) continue
            if (l.contains("원") || l.contains("콜") || l.contains("분")) continue
            val region = l.contains("구 ") || l.contains("동 ") || l.endsWith("동") ||
                l.contains("로 ") || l.contains("길 ") || l.contains("대로") || l.contains("읍") || l.contains("면")
            if (region) out.add(l)
            if (out.size >= 2) break
        }
        return out
    }

    private fun classify(joined: String, app: CallApp): CallType = when (app) {
        // 티맵 대리 — 제휴(오픈콜)와 보통 티맵 콜 둘로만 나눈다.
        CallApp.TMAP -> if (joined.contains("제휴") || joined.contains("오픈콜") || joined.contains("오픈 콜")) {
            CallType.PARTNER
        } else {
            CallType.TMAPCALL
        }
        // 로지·콜마너 — 법인과 일반 둘로만 나눈다. 즉후·후불·배차 같은 상태는 다루지 않는다.
        CallApp.LOGI, CallApp.COLMA ->
            if (joined.contains("법인")) CallType.CORP else CallType.NORMAL
        // 카카오T — 기존 여섯 등급 그대로.
        CallApp.KAKAO -> {
            if (phone070.containsMatchIn(joined) || joined.contains("제휴") ||
                joined.contains("배정취소") || joined.contains("배정 취소")
            ) {
                CallType.PARTNER
            } else if (joined.contains("추천가") || joined.contains("추천 가")) {
                CallType.REC
            } else if (joined.contains("귀가지원") || joined.contains("귀가 지원")) {
                CallType.HOME
            } else if (joined.contains("프리미엄") || joined.contains("VIP") || joined.contains("vip")) {
                CallType.VIP
            } else if (joined.contains("저단가") || joined.contains("칼질")) {
                CallType.LOW
            } else {
                CallType.NORMAL
            }
        }
    }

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
            CallApp.KAKAO -> if (phone070.containsMatchIn(joined) || joined.contains("제휴")) {
                out.add("제휴(070)")
            }
        }
        return out
    }
}
