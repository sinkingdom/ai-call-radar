package com.aicallradar.app.data

import java.util.Locale

/**
 * 앱 안 웹 대시보드 주소를 만든다.
 *
 * - 현재 좌표가 있으면 `?lat=&lng=` 로 넘겨 지도가 내 위치에서 열리게 한다.
 * - 탐색 반경(500m·1km)을 주면 `&radius=500|1000` 을 함께 넘겨 지도 원 크기·주변 콜 필터가
 *   설정 화면과 같은 값으로 열리게 한다. 0 이하면 반경은 넘기지 않는다(웹 페이지 자체 설정을 따른다).
 */
object DashboardUrl {

    fun build(
        base: String,
        lat: Double?,
        lng: Double?,
        radiusM: Int = 0,
        proDriver: Boolean = false,
        corpDriver: Boolean = false,
    ): String {
        val clean = base.trim().trimEnd('/')
        if (clean.isEmpty()) return ""
        // 기사 등급 — 켠 것만 `&pro=1`·`&corp=1` 로 넘긴다(기본 일반 기사).
        val tier = (if (proDriver) "&pro=1" else "") + (if (corpDriver) "&corp=1" else "")
        if (lat == null || lng == null || lat.isNaN() || lng.isNaN()) return clean + rootQuery(tier)
        if (lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) return clean + rootQuery(tier)
        val radius = if (Prefs.RADII.contains(radiusM)) radiusM else 0
        val suffix = if (radius > 0) "&radius=" + radius else ""
        return clean + "/?lat=" + fmt(lat) + "&lng=" + fmt(lng) + suffix + tier
    }

    /**
     * 📊 구역 분석(4번째 탭) 주소 — 8082 의 분석 화면을 앱 안에서 연다.
     *
     * `?view=analysis` 는 웹이 헤더·탭을 접고 구역 분석 화면만 띄우게 하는 표시다.
     * 좌표가 있으면 `&lat=&lng=` 로 넘겨 지도가 내 위치 근처에서 열리게 한다.
     */
    fun buildAnalysis(base: String, lat: Double?, lng: Double?): String {
        val clean = base.trim().trimEnd('/')
        if (clean.isEmpty()) return ""
        val head = clean + "/?view=analysis"
        if (lat == null || lng == null || lat.isNaN() || lng.isNaN()) return head
        if (lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) return head
        return head + "&lat=" + fmt(lat) + "&lng=" + fmt(lng)
    }

    /**
     * 지도 페이지에 넘길 감시 앱 목록 — `localStorage.aicall_apps` 에 넣는 JSON 배열.
     * 순서는 앱 화면과 같은 카카오T · 티맵 · 콜마너 · 로지로 고정해, 같은 설정이면 같은 문자열이 된다.
     */
    fun appsJson(apps: Set<String>): String =
        CallApp.values()
            .map { it.id }
            .filter { apps.contains(it) }
            .joinToString(prefix = "[", postfix = "]", separator = ",") { "\"" + it + "\"" }

    /** 좌표가 없을 때도 등급만은 넘긴다 — `""` 또는 `"?pro=1&corp=1"`. */
    private fun rootQuery(tier: String): String {
        val q = tier.removePrefix("&")
        return if (q.isEmpty()) "/" else "/?" + q
    }

    private fun fmt(value: Double): String = String.format(Locale.US, "%.6f", value)
}
