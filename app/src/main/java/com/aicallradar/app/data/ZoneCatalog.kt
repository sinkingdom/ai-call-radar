package com.aicallradar.app.data

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class Zone(val id: String, val name: String, val lat: Double, val lon: Double)

/** 강남 세부 500m 스팟. 좌표는 근사값(스팟 중심)이며 알림 판정용이다. */
object ZoneCatalog {
    val zones: List<Zone> = listOf(
        Zone("posco", "포스코사거리", 37.5059, 127.0552),
        Zone("samjung", "삼성중앙역", 37.5134, 127.0527),
        Zone("samseong", "삼성역·무역센터", 37.5088, 127.0631),
        Zone("seolleung_s", "선릉역 남단", 37.5040, 127.0489),
        Zone("seolleung_e", "선릉 먹자골목", 37.5053, 127.0501),
        Zone("yeoksam", "역삼역 사거리", 37.5006, 127.0364),
        Zone("hanti", "한티역 사거리", 37.4963, 127.0527)
    )

    fun distanceMeters(lat: Double, lon: Double, zone: Zone): Double {
        val earth = 6371000.0
        val dLat = Math.toRadians(zone.lat - lat)
        val dLon = Math.toRadians(zone.lon - lon)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat)) * cos(Math.toRadians(zone.lat)) * sin(dLon / 2).pow(2)
        return 2 * earth * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    fun nearest(lat: Double, lon: Double): Pair<Zone, Double>? =
        zones.map { it to distanceMeters(lat, lon, it) }.minByOrNull { it.second }

    fun byId(id: String?): Zone? = zones.firstOrNull { it.id == id }
}
