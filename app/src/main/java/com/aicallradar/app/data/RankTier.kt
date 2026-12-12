package com.aicallradar.app.data

/**
 * `AI 예상 순위` 4단계 — 숫자(`1위`·`2번째`) 대신 **말과 색**으로만 보여 준다(v1.0.35).
 *
 * 사용자 확정: 화면을 옆에서 봐도 내 순번이 드러나지 않게 하고, 네 단계로만 알린다.
 *
 * | 단계 | 색 | 추정 순번 | 앞선 비율 |
 * |---|---|---|---|
 * | 최상위권 | 초록 | 1~2 | 70% 이상 |
 * | 상위권 | 하늘 | 3~4 | 40~69% |
 * | 중위권 | 노랑 | 5~7 | 15~39% |
 * | 하위권 | 회색 | 8 이상 · 오픈 대기 | 15% 미만 |
 *
 * 두 기준이 갈리면 **더 보수적인(낮은)** 쪽을 쓴다 — 순번이 8위인데 비율만 보고 `중위권`이라
 * 말하면 실제보다 좋게 보이기 때문이다. 기준값은 이 파일 한 곳에만 둔다.
 *
 * 비율은 `(기기 수 - 순번 + 1) / 기기 수` — 반경 안에서 내가 앞서는 몫이다.
 * 서버는 개인별 수신 수를 익명으로만 세므로, 기기 수와 추정 순번으로 계산한다.
 */
enum class RankTier(val id: String, val label: String, val colorHex: String, val color: Int) {
    TOP("top", "최상위권", "#34D399", 0xFF34D399.toInt()),
    HIGH("high", "상위권", "#38BDF8", 0xFF38BDF8.toInt()),
    MID("mid", "중위권", "#FBBF24", 0xFFFBBF24.toInt()),
    LOW("low", "하위권", "#94A3B8", 0xFF94A3B8.toInt());

    companion object {
        /** 순번 기준 경계 — [maxRank] 까지 그 단계. */
        private val MAX_RANK = mapOf(TOP to 2, HIGH to 4, MID to 7)

        /** 앞선 비율 기준 하한. */
        private val MIN_SHARE = mapOf(TOP to 0.70, HIGH to 0.40, MID to 0.15)

        /** 순번만으로 정한 단계(0 이하 = 오픈 대기 → 하위권). */
        fun byRank(rank: Int): RankTier {
            if (rank <= 0) return LOW
            return when {
                rank <= MAX_RANK.getValue(TOP) -> TOP
                rank <= MAX_RANK.getValue(HIGH) -> HIGH
                rank <= MAX_RANK.getValue(MID) -> MID
                else -> LOW
            }
        }

        /** 순번과 기기 수로 정한 단계 — 둘 중 보수적인 쪽. */
        fun of(rank: Int, drivers: Int): RankTier {
            val byPosition = byRank(rank)
            if (rank <= 0 || drivers <= 0) return byPosition
            val share = (drivers - rank + 1).toDouble() / drivers
            val byShare = when {
                share >= MIN_SHARE.getValue(TOP) -> TOP
                share >= MIN_SHARE.getValue(HIGH) -> HIGH
                share >= MIN_SHARE.getValue(MID) -> MID
                else -> LOW
            }
            return if (byPosition.ordinal >= byShare.ordinal) byPosition else byShare
        }

        /** 수집 대기(콜·기기 모두 0)일 때 — 사용자 확정 `오픈 대기 → 하위권`. */
        fun waiting(): RankTier = LOW

        /** 서버 `/api/summary` 의 `near`(없으면 `ring`)에서 순번·기기 수를 꺼내 단계로. */
        fun fromSummary(near: org.json.JSONObject?): RankTier? {
            if (near == null) return null
            val drivers = near.optInt("drivers_10m", near.optInt("drivers_15m", 0))
            val calls = near.optInt("calls_10m", near.optInt("calls_15m", 0))
            if (drivers <= 0 && calls <= 0) return waiting()
            val rank = if (drivers > 0) drivers else 1
            return of(rank, drivers)
        }

        /** 플로팅 바 문구에 넣을 이름 — 모르면 빈 문자열. */
        fun labelOf(tier: RankTier?): String = tier?.label.orEmpty()
    }
}
