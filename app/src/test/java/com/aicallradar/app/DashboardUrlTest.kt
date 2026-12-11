package com.aicallradar.app

import com.aicallradar.app.data.DashboardUrl
import org.junit.Assert.assertEquals
import org.junit.Test

/** 웹 대시보드를 열 때 내 좌표가 주소로 넘어가는지 확인한다. */
class DashboardUrlTest {

    @Test
    fun addsLatLngQueryWhenFixIsKnown() {
        val url = DashboardUrl.build("http://175.45.201.150:8082", 37.5040123, 127.0489012)
        assertEquals("http://175.45.201.150:8082/?lat=37.504012&lng=127.048901", url)
    }

    @Test
    fun trimsTrailingSlashAndSpaces() {
        val url = DashboardUrl.build("  http://175.45.201.150:8082/  ", 37.5, 127.0)
        assertEquals("http://175.45.201.150:8082/?lat=37.500000&lng=127.000000", url)
    }

    @Test
    fun plainRootWhenNoFixYet() {
        assertEquals("http://175.45.201.150:8082/", DashboardUrl.build("http://175.45.201.150:8082/", null, null))
        assertEquals(
            "http://175.45.201.150:8082/",
            DashboardUrl.build("http://175.45.201.150:8082", Double.NaN, Double.NaN)
        )
    }

    @Test
    fun ignoresOutOfRangeCoordinates() {
        assertEquals("http://h:1/", DashboardUrl.build("http://h:1", 200.0, 400.0))
    }

    @Test
    fun emptyBaseGivesEmptyUrl() {
        assertEquals("", DashboardUrl.build("   ", 37.5, 127.0))
    }

    // ------------------------------------------------------ 탐색 반경(500m / 1km)

    @Test
    fun radiusIsPassedWithTheFix() {
        assertEquals(
            "http://175.45.201.150:8082/?lat=37.504012&lng=127.048901&radius=500",
            DashboardUrl.build("http://175.45.201.150:8082", 37.5040123, 127.0489012, 500)
        )
        assertEquals(
            "http://175.45.201.150:8082/?lat=37.500000&lng=127.000000&radius=1000",
            DashboardUrl.build("http://175.45.201.150:8082", 37.5, 127.0, 1000)
        )
    }

    @Test
    fun radiusOutsideTheTwoOptionsIsNotPassed() {
        assertEquals(
            "http://h:1/?lat=37.500000&lng=127.000000",
            DashboardUrl.build("http://h:1", 37.5, 127.0, 750)
        )
        assertEquals(
            "http://h:1/?lat=37.500000&lng=127.000000",
            DashboardUrl.build("http://h:1", 37.5, 127.0, 0)
        )
    }

    // ------------------------------------------------------ 📊 구역 분석 (4번째 탭)

    @Test
    fun analysisUrlOpensTheZoneViewWithMyFix() {
        assertEquals(
            "http://175.45.201.150:8082/?view=analysis&lat=37.504012&lng=127.048901",
            DashboardUrl.buildAnalysis("http://175.45.201.150:8082", 37.5040123, 127.0489012)
        )
    }

    @Test
    fun analysisUrlWorksWithoutFix() {
        assertEquals("http://h:1/?view=analysis", DashboardUrl.buildAnalysis("http://h:1/", null, null))
        assertEquals("http://h:1/?view=analysis", DashboardUrl.buildAnalysis("http://h:1", 200.0, 400.0))
        assertEquals("", DashboardUrl.buildAnalysis("  ", 37.5, 127.0))
    }

    @Test
    fun appsJsonKeepsTheDriverAppOrder() {
        assertEquals("[\"kakao\",\"tmap\",\"logi\"]", DashboardUrl.appsJson(setOf("logi", "kakao", "tmap")))
        assertEquals("[\"kakao\"]", DashboardUrl.appsJson(setOf("kakao")))
        assertEquals("[]", DashboardUrl.appsJson(emptySet()))
    }
}
