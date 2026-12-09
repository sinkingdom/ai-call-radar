package com.aicallradar.app

/**
 * 레이더 첫 화면 맨 위의 얇은 배너 문구 — '지금 레이더가 못 도는 이유' 하나만 담는다.
 *
 * - 네 가지 권한 중 빠진 것이 있으면 그 이름을 알린다.
 * - 권한은 다 켜졌는데 휴대폰 위치(GPS)만 꺼졌으면 그것을 알린다.
 * - 둘 다 정상이면 null — 배너를 숨긴다. 동네·반경·실수신 순번·추천 스팟은 웹의 첫 통합 카드가 맡는다.
 */
object RadarBanner {

    fun notice(missing: List<String>, gpsOff: Boolean): String? = when {
        missing.isNotEmpty() -> "권한 설정이 필요해요 (" + missing.joinToString("·") + ") · 켜기 →"
        gpsOff -> "휴대폰 위치(GPS)가 꺼져 있어요 · 켜기 →"
        else -> null
    }
}
