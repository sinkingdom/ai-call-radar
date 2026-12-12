package com.aicallradar.app.data

/**
 * 플로팅 바 한 줄 문구 — **켜 둔 콜 앱만** 앱별 최근 건수로 보여 준다.
 *
 * 예) 카카오·티맵·콜마너·로지를 다 켜 두면 `📍 대치4동 · 🔥 500m 최근 30분 카 2 · 티 1 · 콜 0 · 로 0 · 최상위권 · 무료 체험`,
 *     카카오만 켜 두면 `카 2`, 카카오·로지만 켜 두면 `카 2 · 로 1`,
 *     아무것도 안 켜져 있으면 `켜진 앱 없음`.
 *
 * 동네 이름은 [DongLabel]·[DongGeocoder] 가 찾은 지금 동네를 쓰고, 아직 못 찾았으면
 * 마지막으로 찾아 둔 동네([Prefs.lastDong]), 그것도 없으면 `현위치` 를 쓴다.
 * (예전의 강남 7개 스팟 이름 [ZoneLocator.currentZone] 은 더 쓰지 않는다.)
 */
object FloatingBarText {

    /** 집계 창 — 최근 30분(2026-12-10 사용자 확정). */
    const val WINDOW_MS = 30L * 60L * 1000L

    /** 집계 창 이름 — 문구에 그대로 들어간다. */
    const val WINDOW_LABEL = "30분"

    /** 동네 이름을 아직 모를 때의 표시. */
    const val UNKNOWN_DONG = "현위치"

    /** 아무 앱도 켜 두지 않았을 때의 표시. */
    const val NO_APP_TEXT = "켜진 앱 없음"

    /** 표시 순서와 한 글자 이름 — 카카오=카, 티맵=티, 콜마너=콜, 로지=로. */
    val SHORT_NAMES: List<Pair<String, String>> = listOf(
        CallApp.KAKAO.id to "카",
        CallApp.TMAP.id to "티",
        CallApp.COLMA.id to "콜",
        CallApp.LOGI.id to "로"
    )

    /** 앱 id → 한 글자 이름. 모르는 앱이면 빈 문자열. */
    fun shortName(appId: String?): String =
        SHORT_NAMES.firstOrNull { it.first == appId }?.second.orEmpty()

    /**
     * 최근 [windowMs] 안에 받은 콜을 **켜 둔 앱별로** 센다. 표시 순서(카·티·콜·로)로 돌려주고,
     * 켜 둔 앱은 한 건도 없어도 0 으로 들어간다. 꺼 둔 앱은 아예 넣지 않는다.
     */
    fun counts(
        records: List<CallRecord>,
        enabled: Set<String>,
        now: Long,
        windowMs: Long = WINDOW_MS
    ): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        if (enabled.isEmpty()) return out
        for ((id, _) in SHORT_NAMES) {
            if (enabled.contains(id)) out[id] = 0
        }
        if (out.isEmpty()) return out
        for (r in records) {
            val id = r.app
            if (!out.containsKey(id)) continue
            if (now - r.receivedAt > windowMs) continue
            out[id] = (out[id] ?: 0) + 1
        }
        return out
    }

    /** `카 2 · 티 1 · 콜 0 · 로 0` / `카 2` / `켜진 앱 없음`. */
    fun appCountsText(enabled: Set<String>, counts: Map<String, Int>): String {
        val parts = ArrayList<String>(4)
        for ((id, short) in SHORT_NAMES) {
            if (!enabled.contains(id)) continue
            parts.add(short + " " + (counts[id] ?: 0))
        }
        return if (parts.isEmpty()) NO_APP_TEXT else parts.joinToString(" · ")
    }

    /**
     * 플로팅 바에 그대로 넣는 한 줄.
     *
     * `📍 역삼동 · 🔥 500m 최근 30분 카 2 · 티 1 · 콜 0 · 로 0 · 무료 체험`
     * 반경([radius])·등급([tier])은 없으면 그 자리를 빼고 이어 붙인다.
     */
    fun label(
        dong: String?,
        enabled: Set<String>,
        counts: Map<String, Int>,
        radius: String? = null,
        tier: String? = null,
        rankTier: String? = null,
        windowLabel: String = WINDOW_LABEL
    ): String {
        val sb = StringBuilder("📍 ")
        sb.append(dongOrDefault(dong, null))
        val r = radius?.trim().orEmpty()
        if (r.isNotEmpty()) sb.append(" · 🔥 ").append(r)
        val win = windowLabel.trim()
        if (win.isNotEmpty()) sb.append(" 최근 ").append(win).append(' ')
        else sb.append(' ')
        sb.append(appCountsText(enabled, counts))
        // AI 예상 순위는 숫자 대신 4단계 말로만 (v1.0.35) — 앱별 건수 바로 뒤에 붙인다.
        val rt = rankTier?.trim().orEmpty()
        if (rt.isNotEmpty()) sb.append(" · ").append(rt)
        val t = tier?.trim().orEmpty()
        if (t.isNotEmpty()) sb.append(" · ").append(t)
        return sb.toString()
    }

    /** 지금 동네(없으면 마지막으로 찾아 둔 동네, 그것도 없으면 `현위치`). */
    fun dongOrDefault(current: String?, cached: String?): String =
        current?.trim()?.takeIf { it.isNotEmpty() }
            ?: cached?.trim()?.takeIf { it.isNotEmpty() }
            ?: UNKNOWN_DONG
}
