package com.aicallradar.app.data

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** 좌표 사이 거리 계산 — 운행일지의 '배정후이동·운행·자리이동' 거리에 쓴다. */
object GeoMath {

    private const val EARTH_R = 6_371_000.0

    /** 두 좌표 사이 직선 거리(m). 하버사인. */
    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        if (lat1.isNaN() || lon1.isNaN() || lat2.isNaN() || lon2.isNaN()) return 0.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_R * atan2(sqrt(a), sqrt(1 - a))
    }

    /** m → km, 소수 한 자리. */
    fun toKm(meters: Double): Double = (meters / 100.0).roundToInt() / 10.0
}
