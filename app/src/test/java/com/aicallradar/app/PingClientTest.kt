package com.aicallradar.app

import com.aicallradar.app.data.PingClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * 서버로 나가는 출발·도착 값은 **구·동 단위**까지만 남긴다.
 *
 * 개인정보 처리방침·Play 데이터 보안과 실제 전송이 같아야 하므로, 상세 번지·도로명이
 * 핑에 실리지 않는 것을 여기서 고정한다. 주소를 못 읽으면 스팟 이름만 쓴다.
 */
class PingClientTest {

    @Test
    fun streetAddressBecomesDistrictAndDong() {
        assertEquals("강남구 대치동", PingClient.coarsePlace("서울 강남구 대치동 123-4"))
        assertEquals("성남시 분당구 정자동", PingClient.coarsePlace("경기도 성남시 분당구 정자동 100"))
    }

    @Test
    fun rawStreetNumberNeverSurvives() {
        val sent = PingClient.coarsePlace("서울 강남구 역삼동 823-4 역삼빌딩 3층")
        assertFalse(sent, sent.contains("823"))
        assertFalse(sent, sent.contains("빌딩"))
        assertFalse(sent, sent.contains("3층"))
    }

    @Test
    fun landmarkFallsBackToSpotName() {
        // 동 이름이 없는 짧은 장소명은 주소로 보내지 않고 내 500m 스팟 이름만 쓴다.
        assertEquals("한티역 사거리 인근", PingClient.coarsePlace("한티역 1번 출구", "hanti"))
        assertEquals("", PingClient.coarsePlace("한티역 1번 출구", "unknown"))
        assertEquals("", PingClient.coarsePlace("", null))
    }
}
