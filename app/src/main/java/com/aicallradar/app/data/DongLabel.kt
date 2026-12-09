package com.aicallradar.app.data

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 좌표의 '구·동' 이름 만들기.
 *
 * 안드로이드 [android.location.Geocoder] 가 돌려주는 주소 줄은 기기·지역마다 조금씩 다르다.
 * - "대한민국 서울특별시 강동구 천호동 42-5"
 * - "경기도 성남시 분당구 정자동 100"
 * - "부산광역시 해운대구 우동"
 *
 * 화면에는 시·도 아래의 행정 구역만 남겨 "강동구 천호동", "성남시 분당구 정자동" 처럼 보여 준다.
 * 강남 7개 스팟 밖에서도 "강남 스팟 밖 · 삼성역·무역센터 6.5km" 같은 문구 대신 지금 있는 동네가 뜨게 하기 위한 것이다.
 */
object DongLabel {

    /** 캐시를 다시 조회할 최소 이동 거리(m) — 걸어서 150m 넘게 움직였을 때만 지오코딩을 다시 부른다. */
    const val MOVE_THRESHOLD_METERS = 150.0

    private val WHITESPACE = Regex("\\s+")

    /** 주소 앞에 붙는 나라 이름 — 화면에 필요 없다. */
    private val COUNTRY = setOf(
        "대한민국", "한국", "남한", "남북한",
        "south korea", "korea", "republic of korea", "korea, republic of"
    )

    /** 시·도 단위 — 화면에서는 뺀다(성남시 같은 '시'는 남긴다). */
    private val PROVINCE_SUFFIXES = listOf("특별자치도", "특별자치시", "특별시", "광역시", "도")

    /** 읍·면·동 단위 — 화면에 남기는 마지막 이름. */
    private val DONG_SUFFIXES = listOf("동", "가", "읍", "면", "리")

    /**
     * 주소 줄들 중 읽히는 이름을 고른다. 동·읍·면까지 나온 줄을 우선하고,
     * 없으면 첫 번째로 읽힌 '구'까지만이라도 쓴다. 아무것도 못 읽으면 null.
     */
    fun fromAddressLines(lines: List<String?>?): String? {
        var first: String? = null
        for (line in lines.orEmpty()) {
            val name = parse(line) ?: continue
            if (first == null) first = name
            if (hasDong(name)) return name
        }
        return first
    }

    /** "강동구 천호동" 처럼 마지막이 동·읍·면까지 나온 이름인지. */
    fun hasDong(name: String): Boolean {
        val last = name.trim().split(WHITESPACE).lastOrNull() ?: return false
        return DONG_SUFFIXES.any { last.endsWith(it) }
    }

    /** 주소 한 줄 → "강동구 천호동" / "성남시 분당구 정자동". 못 읽으면 null. */
    fun parse(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        val tokens = text.replace(",", " ")
            .split(WHITESPACE)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return null

        val units = tokens.filter { token ->
            !isCountry(token) && !isProvince(token) && isAdminUnit(token)
        }
        if (units.isEmpty()) return null
        return units.joinToString(" ")
    }

    private fun isCountry(token: String): Boolean = COUNTRY.contains(token.lowercase())

    private fun isProvince(token: String): Boolean =
        PROVINCE_SUFFIXES.any { token.endsWith(it) }

    private fun isAdminUnit(token: String): Boolean {
        if (token.length < 2) return false
        if (token.endsWith("시") || token.endsWith("구") || token.endsWith("군")) return true
        return DONG_SUFFIXES.any { token.endsWith(it) }
    }

    /** 두 좌표 사이 거리(m). */
    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earth = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * earth * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    /** 마지막 조회 지점에서 다시 조회할 만큼 움직였는지(아직 조회한 적이 없으면 true). */
    fun movedEnough(
        lat: Double,
        lon: Double,
        fromLat: Double,
        fromLon: Double,
        thresholdMeters: Double = MOVE_THRESHOLD_METERS
    ): Boolean {
        if (fromLat.isNaN() || fromLon.isNaN()) return true
        if (lat.isNaN() || lon.isNaN()) return true
        return distanceMeters(lat, lon, fromLat, fromLon) >= thresholdMeters
    }
}
