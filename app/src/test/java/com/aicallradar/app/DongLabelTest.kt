package com.aicallradar.app

import com.aicallradar.app.data.DongLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 강남 스팟 밖에서도 지금 있는 동네가 뜨도록 — 지오코더 주소 줄에서 '구·동'만 뽑아내는 규칙과
 * 150m 이동 시에만 다시 조회하는 판정을 확인한다.
 */
class DongLabelTest {

    @Test
    fun seoulAddressKeepsGuAndDong() {
        assertEquals(
            "강동구 천호동",
            DongLabel.parse("대한민국 서울특별시 강동구 천호동 42-5")
        )
    }

    @Test
    fun gyeonggiAddressKeepsCityGuDong() {
        assertEquals(
            "성남시 분당구 정자동",
            DongLabel.parse("경기도 성남시 분당구 정자동 100")
        )
    }

    @Test
    fun metropolitanCityDropsPrefix() {
        assertEquals("해운대구 우동", DongLabel.parse("부산광역시 해운대구 우동"))
        assertEquals("연수구 송도동", DongLabel.parse("인천광역시 연수구 송도동"))
    }

    @Test
    fun jejuProvinceDropsPrefix() {
        assertEquals("제주시 노형동", DongLabel.parse("제주특별자치도 제주시 노형동"))
    }

    @Test
    fun commaSeparatedAddressWorks() {
        assertEquals("강남구 역삼동", DongLabel.parse("서울특별시, 강남구, 역삼동"))
    }

    @Test
    fun blankOrUnreadableAddressIsNull() {
        assertNull(DongLabel.parse(null))
        assertNull(DongLabel.parse(""))
        assertNull(DongLabel.parse("   "))
        assertNull(DongLabel.parse("대한민국 서울특별시"))
        // 나라·시도만 있으면 화면은 '내 주변'으로 둔다.
        assertNull(DongLabel.fromAddressLines(listOf("대한민국 서울특별시", null)))
    }

    @Test
    fun firstReadableLineWins() {
        assertEquals(
            "강동구 천호동",
            DongLabel.fromAddressLines(
                listOf(null, "대한민국 서울특별시 강동구 천호동", "서울특별시 강남구 역삼동")
            )
        )
    }

    @Test
    fun lineWithDongIsPreferredOverStreetOnlyLine() {
        // 첫 줄이 도로명(구까지만 읽힘)이면 뒤 줄에서 동까지 나온 이름을 고른다.
        assertEquals(
            "강동구 천호동",
            DongLabel.fromAddressLines(
                listOf("서울특별시 강동구 천호대로 123", "서울특별시 강동구 천호동")
            )
        )
        assertEquals("강동구", DongLabel.fromAddressLines(listOf("서울특별시 강동구 천호대로 123")))
    }

    @Test
    fun streetNameOnlyDoesNotBreakLabel() {
        // 도로명 주소여도 구 이름은 남는다(동 이름이 없으면 구까지만).
        assertEquals("강동구", DongLabel.parse("서울특별시 강동구 천호대로 123"))
    }

    // ------------------------------------------------- 150m 이동 시에만 재조회

    @Test
    fun sameSpotDoesNotRequireNewQuery() {
        assertFalse(
            DongLabel.movedEnough(
                37.5385, 127.1242,
                37.5385, 127.1242
            )
        )
    }

    @Test
    fun neighbourWithinThresholdDoesNotRequireNewQuery() {
        // 약 55m 북쪽 — 아직 같은 동네다.
        assertFalse(DongLabel.movedEnough(37.5390, 127.1242, 37.5385, 127.1242))
    }

    @Test
    fun movingBeyondThresholdRequiresNewQuery() {
        // 약 222m 북쪽 — 다시 조회한다.
        assertTrue(DongLabel.movedEnough(37.5405, 127.1242, 37.5385, 127.1242))
    }

    @Test
    fun neverQueriedRequiresQuery() {
        assertTrue(DongLabel.movedEnough(37.5385, 127.1242, Double.NaN, Double.NaN))
    }
}
