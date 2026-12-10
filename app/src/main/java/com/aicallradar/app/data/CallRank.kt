package com.aicallradar.app.data

/**
 * 콜 1건의 **최근 수신 순서(추정)**.
 *
 * 지금은 서버가 콜별 수신 순서를 내려 주지 않으므로 모든 콜이 [UNKNOWN] 이다. 그래서 화면에는
 * “순서 —” 로만 나오고, 숫자를 지어내지 않는다. 앞으로 서버가 같은 콜(지문 `fp`)을 받은
 * 기기 수(`peers`)와 그중 내 순서(`position`)를 `/api/recent-calls` 응답에 실어 주면
 * [label] 이 “3명 중 2번째” 처럼 바뀐다.
 *
 * - `peers`    : 같은 콜을 받은 기기 수(나 포함). 1이면 나 혼자 받은 콜.
 * - `position` : 그중 내가 받은 순서. 1 = 가장 먼저.
 */
data class CallRank(val peers: Int?, val position: Int?) {

    /** 수신 순서를 실제로 표시할 수 있는 상태인지. */
    val known: Boolean
        get() = peers != null && peers > 0 && position != null && position > 0

    fun label(): String = when {
        !known -> "순서 —"
        peers!! <= 1 -> "단독"
        else -> peers.toString() + "명 중 " + position + "번째"
    }

    /** 접근성·화면 낭독용 설명 — 표본(같은 콜을 받은 기기 수)을 함께 말한다. */
    fun describe(): String = when {
        !known -> "최근 수신 순서(추정) · 표본 없음"
        peers!! <= 1 -> "단독 수신 · 표본 1대"
        else -> "표본 " + peers + "대 중 " + position + "번째 수신(추정)"
    }

    companion object {
        /** 서버 수신 순서 정보가 없을 때. */
        val UNKNOWN = CallRank(null, null)

        /**
         * 기기에 남은 콜 기록에서 순위를 만든다.
         *
         * 지금은 기기 혼자 아는 정보로는 다른 기사의 수신을 알 수 없어 항상 [UNKNOWN] 이다.
         * 서버 연동이 붙으면 이 함수가 `record.fp` 로 조회한 값을 돌려주게 된다.
         */
        fun of(record: CallRecord): CallRank = UNKNOWN
    }
}
