package com.aicallradar.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 상단 얇은 배너는 '지금 레이더가 못 도는 이유' 하나만 담는다.
 * 동네·반경·수익은 웹 통합 카드와 운행일지가 맡으므로 배너에 넣지 않는다.
 */
class RadarBannerTest {

    @Test
    fun namesMissingPermissions() {
        assertEquals(
            "권한 설정이 필요해요 (접근성·위치) · 켜기 →",
            RadarBanner.notice(listOf("접근성", "위치"), gpsOff = true)
        )
    }

    @Test
    fun gpsOffIsShownWhenPermissionsAreFine() {
        assertEquals(
            "휴대폰 위치(GPS)가 꺼져 있어요 · 켜기 →",
            RadarBanner.notice(emptyList(), gpsOff = true)
        )
    }

    @Test
    fun nothingToSayHidesTheBanner() {
        assertNull(RadarBanner.notice(emptyList(), gpsOff = false))
    }
}
