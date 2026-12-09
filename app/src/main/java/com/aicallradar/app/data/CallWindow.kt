package com.aicallradar.app.data

/**
 * 수신 콜 탭의 시간 필터 — `5분` · `10분` · `30분` · `전체`.
 *
 * 첫 화면 지도의 5/10/30분 콜 창과 같은 구간을 쓰고, 기본은 `전체`다(지난 콜까지 모두 보인다).
 * 고른 구간은 목록과 상단 요약 건수에 함께 적용된다.
 */
enum class CallWindow(val id: String, val label: String, val millis: Long?) {
    FIVE("5", "5분", 5L * 60_000L),
    TEN("10", "10분", 10L * 60_000L),
    THIRTY("30", "30분", 30L * 60_000L),
    ALL("all", "전체", null);

    /** 이 구간 안에 들어온 콜만 남긴다(원래 순서 = 최신순 그대로). `전체`는 그대로 돌려준다. */
    fun within(records: List<CallRecord>, now: Long): List<CallRecord> {
        val window = millis ?: return records
        return records.filter { now - it.receivedAt <= window }
    }

    companion object {
        val DEFAULT = ALL

        fun of(id: String?): CallWindow = values().firstOrNull { it.id == id } ?: DEFAULT
    }
}

/** 수신 콜 탭 상단 요약 — 고른 구간의 건수를 먼저 보여 주고 근무일·전체를 곁들인다. */
object CallSummary {

    fun line(all: Int, shown: Int, window: CallWindow, today: Int): String =
        if (window.millis == null) {
            "전체 " + all + "건 · 이번 근무일 " + today + "건"
        } else {
            "최근 " + window.label + " " + shown + "건 · 이번 근무일 " + today + "건 · 전체 " + all + "건"
        }

    /** 목록이 비었을 때의 한 줄 — '기록이 아예 없음'과 '이 구간에만 없음'을 구분한다. */
    fun emptyHint(all: Int, window: CallWindow): String =
        if (window.millis == null) {
            "아직 수신 콜 기록이 없습니다.\n접근성 서비스를 켜면 콜이 뜰 때마다 여기에 쌓입니다."
        } else {
            "최근 " + window.label + " 동안 수신된 콜이 없습니다.\n'전체'를 누르면 지난 콜 " + all + "건을 볼 수 있습니다."
        }
}
