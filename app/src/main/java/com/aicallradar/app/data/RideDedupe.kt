package com.aicallradar.app.data

/**
 * 운행일지에서 **같은 콜이 두 줄로 남는 것**을 막는 규칙 (v1.0.20).
 *
 * 사용자 제보(2026-12-11): "한 콜을 잡았는데 두 콜씩 잡히고, 고객한테 도착 알림 버튼을 누르면 또 잡히고."
 *
 * 배정 완료 화면은 다시 그려질 때마다 조금씩 다르게 읽힌다 — 주소 표기가 `묵동` ↔ `서울 중랑구 묵동` 처럼
 * 달라지고, 요금이 총액(`16,000원`) ↔ 실수령(`수익 12,800`)으로 바뀌며, `고객에게 도착알림` 버튼 문구가
 * 주소 줄에 끼어든다. 지문(`fp`)은 원문 해시라 그때마다 새로 나오고, 그래서 앞 콜이 끝난 것으로 오판해
 * 두 번째 줄이 추가됐다.
 *
 * 그래서 지문이 달라도 **앱·출발지·도착지·요금이 같은 콜을 가리키면** 같은 콜의 화면 갱신으로 본다.
 * 요금은 20%% 수수료 차이(`16,000 ↔ 12,800`)를 같은 요금으로 보고([CallDedupe.faresMatch]),
 * 주소는 한쪽이 다른 쪽을 담고 있으면 같은 곳으로 본다.
 */
object RideDedupe {

    /** 배정 화면 한 장면이 말하는 콜. */
    data class RideScreen(
        val app: String,
        val fare: Int,
        val origin: String,
        val destination: String
    ) {
        companion object {
            fun of(e: RideEntry): RideScreen = RideScreen(e.app, e.fare, e.origin, e.destination)
        }
    }

    /**
     * 두 장면이 같은 콜인가.
     *
     * - 앱이 다르면 다른 콜이다(카카오 콜을 잡은 채 티맵 콜이 같이 뜰 수는 없다).
     * - 요금이 둘 다 읽혔는데 20% 차이 밖이면, 주소가 통째로 겹치지 않는 한 다른 콜이다.
     * - 주소는 **출발지·도착지 양쪽이** 맞아야 한다. 출발지만 같은 것은 흔한 일이라(같은 동네에서 콜이
     *   연달아 뜬다) 그것만으로 합치면 진짜 콜을 잃는다.
     * - 한 칸이 비었거나 `도착지 확인 중` 같은 상태 문구면 아직 안 채워진 칸이므로 같은 콜로 본다.
     */
    fun sameCall(a: RideScreen, b: RideScreen): Boolean {
        if (a.app != b.app) return false
        val fareSame = if (a.fare > 0 && b.fare > 0) {
            CallDedupe.faresMatch(a.fare, b.fare)
        } else {
            true
        }
        val textOverlap = sameText(a.origin, b.origin) || sameText(a.destination, b.destination)
        if (!fareSame && !textOverlap) return false
        return fareSame && sameSide(a.origin, b.origin) && sameSide(a.destination, b.destination)
    }

    /** 같은 쪽 주소인가 — 한쪽이 비었거나(아직 못 읽음), 한쪽이 다른 쪽을 담고 있으면 같은 곳. */
    private fun sameSide(x: String, y: String): Boolean =
        CallDedupe.needsFill(x) || CallDedupe.needsFill(y) || sameText(x, y)

    /** 주소 문구 비교 — 공백을 지우고, 짧은 동네 이름(`묵동`)도 겹침으로 본다. */
    private fun sameText(a: String, b: String): Boolean {
        val x = a.replace(" ", "").replace("\u00A0", "")
        val y = b.replace(" ", "").replace("\u00A0", "")
        if (x.length < 2 || y.length < 2) return false
        return x == y || x.contains(y) || y.contains(x)
    }
}
