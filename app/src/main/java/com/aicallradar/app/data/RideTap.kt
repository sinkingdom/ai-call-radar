package com.aicallradar.app.data

/**
 * `운행 시작`·`운행 완료` **버튼을 누르는 순간**을 알아보는 규칙 (v1.0.32).
 *
 * 사용자 제보(2026-12-12 08:40): "운행 시작 누르자마자 내비로 넘어가서" 운행일지의 `운행` 칸이
 * `—` 로 남는다. 화면을 700ms 마다 긁어 읽는 방식으로는 버튼을 누른 직후 내비 앱이 앞으로 나와
 * `운행중` 화면을 한 번도 못 보는 경우가 생긴다. 그래서 접근성 서비스가 **클릭 이벤트**
 * (`TYPE_VIEW_CLICKED`)로 버튼 글자를 직접 받아 즉시 시각을 찍는다.
 *
 * 판정은 **누른 노드의 글자**로만 한다 — 화면에 깔린 다른 글자(`도착알림`, `배정 완료`)와
 * 헷갈리지 않게 하기 위해서다.
 *
 * - `밀어서 고객에게 도착알림` → [Kind.ARRIVED] (운행 시작이 아니다)
 * - `밀어서 운행시작`·`탑승완료` → [Kind.STARTED]
 * - `운행 완료`·`운행 종료`·`완료처리` → [Kind.COMPLETED]
 * - `배정 완료`·`정산내역` 같은 화면 글자 → null (버튼이 아니다)
 */
object RideTap {

    enum class Kind { ARRIVED, STARTED, COMPLETED }

    /** 출발지 도착 알림 — 운행 시작 전 단계. */
    private val ARRIVE_WORDS = listOf(
        "도착알림", "도착 알림", "고객에게도착", "고객에게 도착", "고객도착", "고객 도착",
        "출발지도착", "출발지 도착", "픽업도착", "픽업 도착"
    )

    /** 운행 시작 버튼. */
    private val START_WORDS = listOf("운행시작", "운행 시작", "탑승완료", "탑승 완료", "픽업완료", "픽업 완료")

    /** 운행 완료 버튼 — 사용자가 정한 `운행 완료`(`운행 종료`·`완료처리` 포함). */
    private val COMPLETE_WORDS = listOf(
        "운행완료", "운행 완료", "운행종료", "운행 종료", "완료처리", "완료 처리", "정산완료", "정산 완료"
    )

    /**
     * 누른 노드의 글자 하나 → 어떤 버튼인가.
     *
     * @return 버튼이 아니면 null
     */
    fun kindOf(label: String?): Kind? {
        val t = (label ?: "").replace("\u00A0", " ").trim()
        if (t.isEmpty() || t.length > 80) return null
        val c = t.replace(" ", "")
        // `도착알림` 을 먼저 본다 — `고객에게 도착알림` 을 운행 시작으로 읽으면 안 된다.
        if (ARRIVE_WORDS.any { c.contains(it.replace(" ", "")) }) return Kind.ARRIVED
        if (COMPLETE_WORDS.any { c.contains(it.replace(" ", "")) }) return Kind.COMPLETED
        if (START_WORDS.any { c.contains(it.replace(" ", "")) }) return Kind.STARTED
        return null
    }

    /**
     * 클릭 이벤트에서 긁은 글자 여러 개 → 하나의 판정.
     *
     * 한 노드에 글자가 여럿 붙어 올 때(버튼 컨테이너 + 자식 텍스트)는 **완료 > 시작 > 도착** 순으로
     * 강한 쪽을 고른다. 어느 쪽이든 화면 낭독으로는 한 번에 오지 않는 조합이라, 실제로는 글자 하나만 걸린다.
     */
    fun kindOf(vararg labels: String?): Kind? = kindOfAll(labels.toList())

    fun kindOfAll(labels: List<String?>): Kind? {
        var kind: Kind? = null
        for (l in labels) {
            when (kindOf(l)) {
                Kind.COMPLETED -> return Kind.COMPLETED
                Kind.STARTED -> kind = Kind.STARTED
                Kind.ARRIVED -> if (kind == null) kind = Kind.ARRIVED
                null -> Unit
            }
        }
        return kind
    }

    /** 로지 `상세배차정보` 의 `완료처리` — 운행 시작 전에 실수로 스칠 수 있는 버튼. */
    fun isAmbiguousComplete(label: String?): Boolean {
        val c = (label ?: "").replace("\u00A0", " ").replace(" ", "")
        return c.contains("완료처리")
    }

    /**
     * 기사 앱이 운행 시작과 함께 **앞으로 띄우는 내비 앱** 패키지 (v1.0.32).
     *
     * 운행 시작 버튼을 누르면 카카오 T 대리가 내비를 자동으로 열어 주는데, 그 순간 클릭 이벤트조차
     * 놓쳤을 때를 위한 보조 안전망이다 — `도착알림` 을 거친 콜에서만 이 전환을 운행 시작으로 본다.
     */
    private val NAV_PACKAGES = listOf(
        "com.locnall.KimGiSa",   // 김기사
        "com.skt.tmap.ku",       // 티맵
        "com.nhn.android.nmap",  // 네이버 지도
        "com.kakao.navi"         // 카카오내비
    )

    /** 이 패키지가 내비 앱인가. */
    fun isNavApp(pkg: String?): Boolean {
        val p = (pkg ?: "").trim()
        if (p.isEmpty()) return false
        return NAV_PACKAGES.any { it.equals(p, ignoreCase = true) }
    }
}
