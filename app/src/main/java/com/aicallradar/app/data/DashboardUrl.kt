package com.aicallradar.app.data

import java.util.Locale

/** 앱 안 웹 대시보드 주소를 만든다. 현재 좌표가 있으면 `?lat=&lng=` 로 넘겨 지도가 내 위치에서 열리게 한다. */
object DashboardUrl {

    fun build(base: String, lat: Double?, lng: Double?): String {
        val clean = base.trim().trimEnd('/')
        if (clean.isEmpty()) return ""
        if (lat == null || lng == null || lat.isNaN() || lng.isNaN()) return clean + "/"
        if (lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) return clean + "/"
        return clean + "/?lat=" + fmt(lat) + "&lng=" + fmt(lng)
    }

    private fun fmt(value: Double): String = String.format(Locale.US, "%.6f", value)
}
