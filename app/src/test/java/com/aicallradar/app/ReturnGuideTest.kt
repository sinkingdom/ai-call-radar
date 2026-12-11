package com.aicallradar.app

import com.aicallradar.app.data.ReturnCatalog
import com.aicallradar.app.data.ReturnGuide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 복귀 안내 계산 — 38곳·7권역 카탈로그, 지금 위치의 기본 권역, 거점 전환.
 *
 * 정류장·역 이름·좌표는 카탈로그(지도 데이터) 실측값이므로, 대치동 좌표에서 가까운 거점이
 * 강남역으로 나오는지, 서울에서 다른 서울 거점(종각역)으로 바꾸면 그 거점 주변 역·정류장으로
 * 바로 바뀌는지까지 고정한다(실시간 도착시간은 만들지 않는다).
 */
class ReturnGuideTest {

    private val daechi = 37.5001 to 127.0545       // 대치4동 (서울 강남구)
    private val suwon = 37.2639 to 127.0347        // 수원 인계동
    private val incheon = 37.4474 to 126.7063      // 인천 구월동

    @Test
    fun needsCoordinates() {
        assertNull(ReturnGuide.compute(null, null, null, null))
        assertNull(ReturnGuide.compute(Double.NaN, 127.0, null, null))
        assertNull(ReturnGuide.compute(0.0, 0.0, null, null))
    }

    @Test
    fun catalogHas38SpotsIn7RegionsAlphabetically() {
        assertEquals(38, ReturnCatalog.spots.size)
        assertEquals(
            listOf("서울", "인천", "부천", "경기 남부", "경기 중부", "경기 서부", "경기 북부"),
            ReturnCatalog.regions
        )
        val expected = mapOf(
            "서울" to listOf(
                "가락시장역", "강남역", "구로디지털단지역", "발산역", "사당역", "신사역", "영등포역",
                "이태원역", "잠실역", "종각역", "학동사거리", "한남동", "합정역"
            ),
            "인천" to listOf(
                "계양구청", "구월동 먹자", "부평역", "송도 라마다호텔", "송도 인천대입구역",
                "송도 해양경찰청", "토지금고시장"
            ),
            "부천" to listOf("상동역", "신중동역"),
            "경기 남부" to listOf(
                "기흥구청", "동탄 북광장", "수지구청", "영통", "오산시청", "인계동", "정자역"
            ),
            "경기 중부" to listOf("금정역", "산본역", "안양역", "평촌역"),
            "경기 서부" to listOf("고잔역", "중앙역"),
            "경기 북부" to listOf("라페스타", "야당역", "의정부역")
        )
        var total = 0
        expected.forEach { (region, names) ->
            val got = ReturnCatalog.spotsIn(region).map { it.name }
            assertEquals(region, names, got)      // 권역 안 가나다 순까지 그대로
            total += got.size
        }
        assertEquals(38, total)
    }

    @Test
    fun removedSpotsAreGoneAndNewSpotsHaveRealCoordinates() {
        listOf("동서울터미널", "동탄역", "동탄 남광장").forEach { name ->
            assertNull(name, ReturnCatalog.spots.firstOrNull { it.name == name })
        }
        val newSpots = listOf(
            "가락시장역" to (37.4931 to 127.1183),
            "구로디지털단지역" to (37.4853 to 126.9015),
            "신사역" to (37.5163 to 127.0200),
            "이태원역" to (37.5345 to 126.9946),
            "종각역" to (37.5702 to 126.9832),
            "학동사거리" to (37.5231 to 127.0391),
            "토지금고시장" to (37.4510 to 126.6385),
            "의정부역" to (37.7387 to 127.0459)
        )
        newSpots.forEach { (name, pos) ->
            val s = ReturnCatalog.spots.firstOrNull { it.name == name }
            assertNotNull(name, s)
            assertEquals(name, pos.first, s!!.lat, 0.01)
            assertEquals(name, pos.second, s.lng, 0.01)
            val anchor = ReturnCatalog.anchor(name)
            assertNotNull("$name 앵커", anchor)
            assertTrue("$name 정류장", anchor!!.stops.isNotEmpty())
        }
    }

    @Test
    fun legacyKeysMigrateSafely() {
        assertEquals("dongtan_n", ReturnCatalog.migrateKey("dongtan_st"))
        assertEquals("dongtan_n", ReturnCatalog.migrateKey("dongtan_s"))
        assertEquals("jamsil", ReturnCatalog.migrateKey("dst"))
        assertEquals("gangnam", ReturnCatalog.migrateKey("gangnam"))
        assertNull(ReturnCatalog.migrateKey("없는키"))
        assertNull(ReturnCatalog.migrateKey(null))
    }

    @Test
    fun daechiDefaultsToSeoulAndGangnam() {
        val r = ReturnGuide.compute(daechi.first, daechi.second, null, null)
        assertNotNull(r)
        r!!
        assertEquals("서울", r.region)                       // 기본 권역 = 가장 가까운 거점의 권역
        assertEquals("강남역", r.selected.spot.name)
        assertTrue(r.selected.distM in 2000..2700)
        assertEquals("강남역", r.stations.first().name)        // 선택한 거점 주변 역
        assertTrue(r.stops.isNotEmpty())
        assertTrue(r.headline(), r.headline().startsWith("복귀 강남역"))
        // 서울 권역 칩에는 13곳이 가나다 순으로 들어 있다
        assertEquals(13, r.spotsOf("서울").size)
        assertEquals("가락시장역", r.spotsOf("서울").first().spot.name)
    }

    @Test
    fun seoulCardLetsTheDriverPickAnotherSeoulSpot() {
        val r = ReturnGuide.compute(daechi.first, daechi.second, null, null)!!

        // 강남역 → 종각역으로 칩을 누른 것과 같은 전환
        val jonggak = r.select("jonggak")
        assertEquals("종각역", jonggak.selected.spot.name)
        assertEquals("서울", jonggak.selectedRegion)
        assertEquals("종각역", jonggak.stations.first().name)
        assertTrue(jonggak.stops.first().name, jonggak.stops.first().name.contains("종각"))
        assertTrue(jonggak.selected.distM > r.selected.distM)   // 종각역이 더 멀다
        assertTrue(jonggak.headline(), jonggak.headline().startsWith("복귀 종각역"))

        // compute 에 고른 키를 그대로 넘겨도 같은 결과 — 화면을 다시 그려도 선택이 유지된다
        val again = ReturnGuide.compute(daechi.first, daechi.second, null, null, "jonggak")!!
        assertEquals("종각역", again.selected.spot.name)

        // 이태원역으로 한 번 더
        val itaewon = jonggak.select("itaewon")
        assertEquals("이태원역", itaewon.selected.spot.name)
        assertEquals("이태원역", itaewon.stations.first().name)

        // 모르는 키는 아무것도 바꾸지 않는다
        assertSame(itaewon, itaewon.select("없는키"))
        assertSame(itaewon, itaewon.select(null))
    }

    @Test
    fun suwonDefaultsToGyeonggiSouthAndSwitchesBetweenSpots() {
        val r = ReturnGuide.compute(suwon.first, suwon.second, null, null)!!
        assertEquals("경기 남부", r.region)
        assertEquals("인계동", r.selected.spot.name)
        assertEquals("수원시청역", r.stations.first().name)
        assertEquals(
            listOf("기흥구청", "동탄 북광장", "수지구청", "영통", "오산시청", "인계동", "정자역"),
            r.spotsOf("경기 남부").map { it.spot.name }
        )

        // 인계동 ↔ 영통 ↔ 동탄 북광장 전환
        val yeongtong = r.select("yeongtong")
        assertEquals("영통", yeongtong.selected.spot.name)
        assertEquals("영통역", yeongtong.stations.first().name)

        val dongtan = yeongtong.select("dongtan_n")
        assertEquals("동탄 북광장", dongtan.selected.spot.name)
        assertEquals("경기 남부", dongtan.selectedRegion)
        assertTrue(dongtan.stops.first().name, dongtan.stops.first().name.contains("동탄"))
    }

    @Test
    fun regionChipFromSeoulPicksNearestSpotOfThatRegion() {
        val r = ReturnGuide.compute(daechi.first, daechi.second, null, null)!!
        // 대치동에서 경기 남부로 권역 칩을 누르면 그 권역에서 가장 가까운 정자역
        val gyeonggi = r.selectRegion("경기 남부")
        assertEquals("정자역", gyeonggi.selected.spot.name)
        assertEquals("경기 남부", gyeonggi.selectedRegion)
        // 인천으로 바꾸면 인천에서 가장 가까운 거점
        val incheonPick = r.selectRegion("인천")
        assertEquals("인천", incheonPick.selectedRegion)
        assertTrue(incheonPick.selected.spot.name, ReturnCatalog.spotsIn("인천").any { it.name == incheonPick.selected.spot.name })
    }

    @Test
    fun incheonDefaultsToIncheonRegion() {
        val r = ReturnGuide.compute(incheon.first, incheon.second, null, null)!!
        assertEquals("인천", r.region)
        assertEquals("구월동 먹자", r.selected.spot.name)
        assertEquals(7, r.spotsOf("인천").size)
        assertEquals("계양구청", r.spotsOf("인천").first().spot.name)
    }

    @Test
    fun workAndHomeTargetsComeFirstAndLegacyKeysMigrate() {
        val r = ReturnGuide.compute(daechi.first, daechi.second, "dongtan_st", "suji")!!
        assertEquals("work", r.targets.first().kind)
        assertEquals("영업 거점", r.targets.first().label)
        assertEquals("동탄 북광장", r.targets.first().spot.name)   // dongtan_st → 동탄 북광장
        assertTrue(r.targets.any { it.kind == "home" && it.spot.name == "수지구청" })

        // 삭제된 동서울터미널(dst)은 잠실역으로 옮겨진다
        val dst = ReturnGuide.compute(daechi.first, daechi.second, "dst", null)!!
        assertEquals("잠실역", dst.targets.first().spot.name)

        // 영업 거점을 안 골랐으면 가장 가까운 서울 허브가 첫 목적지
        val auto = ReturnGuide.compute(daechi.first, daechi.second, null, null)!!
        assertEquals("hub", auto.targets.first().kind)
        assertEquals("강남역", auto.targets.first().spot.name)
    }

    @Test
    fun hereStationIsTheOneAtTheDriversFeet() {
        val r = ReturnGuide.compute(daechi.first, daechi.second, null, null)!!
        assertEquals("한티역", r.hereStation?.name)
        assertTrue(r.hereStation!!.distM in 300..700)
        assertNotNull(r.hereStop)
        assertTrue(r.hereStop!!.distM < r.hereStation!!.distM)
    }

    @Test
    fun distanceHelperIsMeterAccurate() {
        val d = ReturnGuide.distanceM(37.4980, 127.0280, 37.4980, 127.0280)
        assertEquals(0.0, d, 0.001)
        val oneKm = ReturnGuide.distanceM(37.5000, 127.0000, 37.5000, 127.0116)
        assertTrue(oneKm in 1000.0..1060.0)
    }
}
