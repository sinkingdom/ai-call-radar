package com.aicallradar.app.data

import kotlin.math.abs

/**
 * 같은 콜인지 가리는 규칙 — 화면이 바뀌어도 콜 하나는 한 건으로 남긴다.
 *
 * 카카오 T 대리는 콜 하나가 화면 전환마다 조금씩 다르게 읽힌다(2026-12-10 실기기):
 * `추천가 · 18,600P · 서울 중랑구 묵동 → 도착지 확인 중` →
 * `제휴(070) · 실수령 14,880원 · 내 반경 500m · 중랑구 묵동 → 동 수집 대기` →
 * `일반 · 18,600P · 바로 길안내 → 서울 중랑구 묵동 아름드리치과의원`.
 * 등급·주소 문구가 달라 지문(`fp`)이 매번 새로 나오고, 그래서 같은 콜이 3~4건으로
 * 기록·전송되던 것을 **같은 앱 + 3분 안 + 같은 요금 + 같은 구·동**이면 한 건으로 본다.
 *
 * 요금은 화면 표기가 갈린다 — 현금 콜은 카카오가 수수료 20%를 뺀 실수령으로 띄워
 * `14,880원` 이 `18,600P` 와 같은 콜이다([faresMatch]).
 *
 * 다만 같은 동네에 같은 요금 콜이 연달아 뜨는 일은 실제로 있다. 그래서 **양쪽 주소가 모두
 * 온전히 읽힌 콜**은 주소가 겹칠 때만 같은 콜로 본다 — 진짜 콜 알림을 합쳐 놓치는 쪽이
 * 알림이 한 번 더 오는 쪽보다 훨씬 나쁘기 때문이다(내 판단, 2026-12-10).
 */
object CallDedupe {

    /** 이 시간 안에 같은 앱·같은 요금·같은 동네로 다시 잡히면 같은 콜로 본다. */
    const val WINDOW_MS = 3L * 60L * 1000L

    /**
     * 아주 짧은 창(v1.0.20) — 화면 스크롤·머리말 누출로 주소가 통째로 갈려도 같은 콜로 본다.
     *
     * 실서버 `recent-calls` 30분 데이터(2026-12-11)에서 같은 요금이 3~22초 간격으로 두 줄씩 쌓였다:
     * `28,800P · 역삼동→만안구 안양동` / `28,800P · 구의제1동→구의제1동`,
     * `21,600P · 역삼1동→역삼1동` / `21,600P · 구의제1동→구의제1동`,
     * `20,000P · 여의도동→(빈값)` / `20,000P · 삼성동→(빈값)`.
     * 콜 카드가 다시 그려지며 화면 위쪽 동네 이름이 주소 두 칸에 함께 잡히거나(주소 누출)
     * 한 칸이 비어 버려 구·동 겹침 규칙만으로는 다른 콜로 갈라졌다.
     * 45초로 두는 이유: 1분이 넘으면 같은 동네의 진짜 새 콜을 합쳐 알림을 지우는 위험이 커진다.
     */
    const val NEAR_WINDOW_MS = 45L * 1000L

    /** 주소가 아니라 화면 상태 문구인 줄 — '같은 콜의 아직 안 채워진 칸'으로 친다. */
    private val PLACEHOLDER = listOf(
        "확인중", "수집대기", "수집중", "계산중", "미정", "대기중",
        "길안내", "내반경", "반경내", "콜대기", "없음"
    )

    /** `동`으로 끝나지만 동네 이름이 아닌 말. */
    private val DONG_STOP = setOf(
        "자동", "이동", "활동", "공동", "운동", "노동", "변동", "진동",
        "작동", "유동", "부동", "동일", "동시", "동네", "공동"
    )

    /** `구`로 끝나지만 동네 이름이 아닌 말. */
    private val GU_STOP = setOf(
        "연구", "요구", "도구", "기구", "문구", "친구", "신구", "경구",
        "광구", "축구", "야구", "농구", "내구", "외구"
    )

    /** 동네 낱말 — `구의제1동`·`역삼1동`처럼 숫자가 들어간 이름도 한 낱말로 본다. */
    private val PLACE_RUN = Regex("[가-힣][가-힣0-9]{0,5}")

    /** 같은 콜인지 비교할 값만 추린 것 — 화면 문구가 아니라 이 값으로 견준다. */
    data class Identity(
        val app: String,
        val fare: Int,
        val origin: String,
        val destination: String,
        val atMs: Long
    )

    fun identity(r: CallRecord): Identity =
        Identity(r.app, r.fare, r.origin, r.destination, r.receivedAt)

    fun identity(app: String, fare: Int, origin: String, destination: String, atMs: Long): Identity =
        Identity(app, fare, origin, destination, atMs)

    /**
     * 20% 수수료만큼 다른 요금 표기를 같은 요금으로 본다(18,600 ↔ 14,880).
     * 한쪽이 실수령, 다른 쪽이 요금으로 찍힌 같은 콜이다.
     */
    fun faresMatch(a: Int, b: Int): Boolean {
        if (a <= 0 || b <= 0) return false
        if (a == b) return true
        val hi = maxOf(a, b).toDouble()
        val lo = minOf(a, b).toDouble()
        return abs(lo / hi - 0.8) <= 0.02
    }

    /** 주소에서 구·동 이름만 뽑는다. `내 반경 500m · 중랑구 묵동` → {중랑구, 묵동}. */
    fun places(text: String): Set<String> {
        if (text.isBlank()) return emptySet()
        val out = LinkedHashSet<String>()
        for (token in PLACE_RUN.findAll(text).map { it.value }) {
            if (token.length < 2 || token.length > 6) continue
            when {
                token.endsWith("동") && token !in DONG_STOP -> out.add(token)
                token.endsWith("구") && token !in GU_STOP -> out.add(token)
                token.endsWith("읍") || token.endsWith("면") || token.endsWith("시") -> out.add(token)
            }
        }
        return out
    }

    /** 주소 칸이 비었거나 `도착지 확인 중` 같은 상태 문구인가 — 아직 채워지지 않은 칸. */
    fun needsFill(text: String): Boolean {
        val t = text.replace(" ", "").replace("\u00A0", "")
        if (t.isEmpty()) return true
        return PLACEHOLDER.any { t.contains(it) }
    }

    /** 두 주소 문구가 같은 곳인가 — 한쪽이 다른 쪽을 그대로 담고 있으면 같은 주소로 본다. */
    private fun sameText(a: String, b: String): Boolean {
        val x = a.replace(" ", "")
        val y = b.replace(" ", "")
        if (x.length < 4 || y.length < 4) return false
        return x == y || x.contains(y) || y.contains(x)
    }

    /**
     * 출발지·도착지 칸이 같은 동네로 읽혔는가 — 화면 머리말(현재 동네)이 두 칸에 함께 잡힌 상태.
     * `구의제1동 → 구의제1동`, `강남구 역삼동 → 역삼동` 처럼 한 칸이 진짜 주소가 아니다.
     */
    private fun leakedBothSlots(i: Identity): Boolean {
        val po = places(i.origin)
        val pd = places(i.destination)
        if (po.isEmpty() || pd.isEmpty()) return false
        return po == pd
    }

    /**
     * 한 낱말짜리 동네 이름으로만 된 주소 칸 — `역삼동` · `포천시`.
     * 진짜 주소(도로명·건물명이 붙은 것)와 달리, 화면이 다시 그려지며 칸이 밀리면 서로 자리를 바꾼다.
     */
    private fun thinAddressPlaces(i: Identity): Set<String> {
        val out = LinkedHashSet<String>()
        for (slot in listOf(i.origin, i.destination)) {
            val t = slot.trim()
            if (t.isEmpty() || t.contains(" ")) continue
            val p = places(t)
            if (p.size == 1) out.addAll(p)
        }
        return out
    }

    /** 두 장면의 주소 칸이 서로 자리를 바뀐 낡은 동네 이름을 함께 가지고 있는가 — 같은 카드의 재읽기. */
    private fun crossedThinPlaces(a: Identity, b: Identity): Boolean {
        val ta = thinAddressPlaces(a)
        if (ta.isEmpty()) return false
        val pb = places(b.origin) + places(b.destination)
        return ta.any { it in pb }
    }

    /**
     * 같은 콜인가.
     *
     * 1) 같은 앱, 2) 3분 안, 3) 같은 요금(20% 차이 포함).
     * 4) **45초 안**에 다시 잡혔고 구·동이 겹치거나 한 칸이 비었거나 두 칸이 같은 동네로 읽혔으면 같은 콜이다
     *    한 낱말 주소가 자리를 바꿔 읽혔거나 하면 같은 콜이다
     *    (v1.0.20 — 화면이 다시 그려지며 주소가 갈리는 경우).
     * 5) 그 밖에는 구·동이 하나도 안 겹치면 다른 콜, 한쪽 주소가 덜 읽혔으면 같은 콜,
     *    아니면 출발지·도착지 문구가 겹칠 때만 같은 콜로 본다.
     * 같은 동네 같은 요금의 진짜 새 콜을 합쳐 알림을 지우는 쪽이 더 나쁘므로, 주소 증거 없이는 합치지 않는다.
     */
    fun sameCall(a: Identity, b: Identity): Boolean {
        if (a.app != b.app) return false
        if (a.atMs <= 0L || b.atMs <= 0L) return false
        val gap = abs(a.atMs - b.atMs)
        if (gap > WINDOW_MS) return false
        if (!faresMatch(a.fare, b.fare)) return false

        val pa = places(a.origin) + places(a.destination)
        val pb = places(b.origin) + places(b.destination)
        val overlap = pa.isNotEmpty() && pb.isNotEmpty() && pa.any { it in pb }
        val partial = needsFill(a.origin) || needsFill(a.destination) ||
            needsFill(b.origin) || needsFill(b.destination) ||
            leakedBothSlots(a) || leakedBothSlots(b)

        // 45초 안 같은 요금 — 주소가 한 칸 갈려도 같은 콜의 화면 갱신으로 본다.
        // 다만 양쪽 주소가 다 온전히 읽힌 서로 다른 콜은 합치지 않는다(아래 crossedThinPlaces 참고).
        val near = gap <= NEAR_WINDOW_MS
        if (near && (partial || crossedThinPlaces(a, b) || crossedThinPlaces(b, a))) return true

        if (pa.isNotEmpty() && pb.isNotEmpty() && !overlap) return false
        if (partial) return true
        return sameText(a.origin, b.origin) || sameText(a.destination, b.destination)
    }

    /** 이미 쌓인 수신 기록 중 같은 콜. 없으면 null. */
    fun findSameCall(known: List<CallRecord>, target: Identity, limit: Int = 40): CallRecord? =
        known.take(limit).firstOrNull { sameCall(identity(it), target) }

    /**
     * 같은 콜로 판정된 기존 줄에 이번 화면에서 더 잘 읽힌 값만 채운다.
     * 처음 잡힌 시각·등급·요금은 그대로 둔다(사용자가 처음 본 그 콜이 기준).
     */
    fun enrich(old: CallRecord, fresh: CallRecord): CallRecord {
        var out = old
        if (needsFill(old.origin) && !needsFill(fresh.origin)) out = out.copy(origin = fresh.origin)
        if (needsFill(old.destination) && !needsFill(fresh.destination)) {
            out = out.copy(destination = fresh.destination)
        }
        if (out.badges.isEmpty() && fresh.badges.isNotEmpty()) out = out.copy(badges = fresh.badges)
        if (out.zoneId == "unknown" && fresh.zoneId.isNotBlank() && fresh.zoneId != "unknown") {
            out = out.copy(zoneId = fresh.zoneId)
        }
        return out
    }
}
