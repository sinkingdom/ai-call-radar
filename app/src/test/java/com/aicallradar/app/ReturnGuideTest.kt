package com.aicallradar.app

import com.aicallradar.app.data.ReturnCatalog
import com.aicallradar.app.data.ReturnGuide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 복귀 안내 계산 — 좌표·목적지·정류장/역 거리.
 *
 * 정류장·역 이름·좌표는 카탈로그(지도 데이터) 실측값이므로, 대치동 좌표에서
 * 가까운 역이 한티역 근처로 나오는지까지 고정한다(실시간 도착시간은 만들지 않는다).
 */
class ReturnGuideTest {

    private val daechi = 37.5001 to 127.0545

    @Test
    fun needsCoordinates() {
        assertNull(ReturnGuide.compute(null, null, null, null))
        assertNull(ReturnGuide.compute(Double.NaN, 127.0, null, null))
        assertNull(ReturnGuide.compute(0.0, 0.0, null, null))
    }

    @Test
    fun nearestSpotAndNearbyStopsFromDaechi() {
        val r = ReturnGuide.compute(daechi.first, daechi.second, null, null)
        assertNotNull(r)
        r!!
        // 대치4동에서 가장 가까운 복귀 스팟은 강남역(약 2.3km)
        assertEquals("강남역", r.nearest.first().name)
        assertTrue(r.nearestDistM in 2000..2700)
        // 걸어서 갈 수 있는 한티역·정류장이 2km 안에 잡힌다
        assertTrue(r.stations.isNotEmpty())
        assertEquals("한티역", r.stations.first().name)
        assertTrue(r.stations.first().distM in 300..700)
        assertTrue(r.stops.isNotEmpty())
        assertTrue(r.stops.first().distM < r.stations.first().distM)
    }

    @Test
    fun workAndHomeTargetsComeFirst() {
        val r = ReturnGuide.compute(daechi.first, daechi.second, "dongtan_st", "suji")!!
        assertEquals("work", r.targets.first().kind)
        assertEquals("영업 거점", r.targets.first().label)
        assertEquals("동탄역", r.targets.first().spot.name)
        assertTrue(r.targets.any { it.kind == "home" && it.spot.name == "수지구청" })
        // 영업 거점을 안 골랐으면 가장 가까운 서울 허브가 첫 목적지
        val auto = ReturnGuide.compute(daechi.first, daechi.second, null, null)!!
        assertEquals("hub", auto.targets.first().kind)
        assertEquals("강남역", auto.targets.first().spot.name)
    }

    @Test
    fun headlineShowsSpotAndStop() {
        val r = ReturnGuide.compute(daechi.first, daechi.second, null, null)!!
        val line = r.headline()
        assertTrue(line, line.startsWith("복귀 강남역"))
        assertTrue(line, line.contains("정류장"))
    }

    @Test
    fun catalogCoversEveryConfirmedSpot() {
        // 사용자가 확정한 서울 8대 허브 + 경기·인천 스팟 25곳
        assertEquals(33, ReturnCatalog.spots.size)
        assertEquals(8, ReturnCatalog.spots.count { it.hub })
        listOf("강남역", "사당역", "한남동", "잠실역", "동서울터미널", "영등포역", "합정역", "발산역")
            .forEach { name -> assertTrue(name, ReturnCatalog.spots.any { it.name == name && it.hub }) }
        listOf("정자역", "인계동", "영통", "동탄역", "동탄 북광장", "동탄 남광장", "평촌역", "안양역",
            "금정역", "산본역", "오산시청", "고잔역", "중앙역", "신중동역", "상동역", "부평역", "계양구청",
            "구월동 먹자", "송도 라마다호텔", "송도 인천대입구역", "송도 해양경찰청", "라페스타", "야당역",
            "수지구청", "기흥구청")
            .forEach { name -> assertTrue(name, ReturnCatalog.spots.any { it.name == name && !it.hub }) }
    }

    @Test
    fun distanceHelperIsMeterAccurate() {
        val d = ReturnGuide.distanceM(37.4980, 127.0280, 37.4980, 127.0280)
        assertEquals(0.0, d, 0.001)
        val oneKm = ReturnGuide.distanceM(37.5000, 127.0000, 37.5000, 127.0116)
        assertTrue(oneKm in 1000.0..1060.0)
    }
}
