package com.aicallradar.app

import com.aicallradar.app.data.CallDedupe
import com.aicallradar.app.data.CallRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 같은 콜 하나가 3~4건으로 갈라지던 문제(v1.0.18).
 *
 * 2026-12-10 실기기 알림 캡처(IMG_8910)의 세 줄을 그대로 옮겨 왔다 — 같은 콜인데
 * 등급·요금 표기·주소가 조금씩 달라 지문(fp)이 매번 달랐다.
 */
class CallDedupeTest {

    private val base = 1_796_900_000_000L

    private fun call(
        at: Long,
        type: String = "rec",
        fare: Int = 18600,
        origin: String = "중랑구 묵동",
        destination: String = "도착지 확인 중",
        app: String = "kakao",
        badges: List<String> = emptyList()
    ) = CallRecord(
        id = "call-$at",
        receivedAt = at,
        eventAt = at,
        pkg = "com.kakao.wheel.driver",
        app = app,
        type = type,
        origin = origin,
        destination = destination,
        fare = fare,
        isCash = false,
        netFare = fare,
        badges = badges,
        fp = "fp-$at-$type",
        zoneId = "unknown",
        raw = ""
    )

    private val firstCapture = call(base, type = "rec", origin = "중랑구 묵동", destination = "도착지 확인 중")
    private val secondCapture = call(base + 95_000L, type = "partner", origin = "중랑구 묵동", destination = "동 수집 대기")
    private val thirdCapture = call(base + 150_000L, type = "normal", origin = "", destination = "중랑구 묵동")

    // ------------------------------------------------------------ 같은 콜 합치기

    @Test
    fun oneCallCapturedThreeTimesIsOneCall() {
        assertTrue(CallDedupe.sameCall(CallDedupe.identity(firstCapture), CallDedupe.identity(secondCapture)))
        assertTrue(CallDedupe.sameCall(CallDedupe.identity(firstCapture), CallDedupe.identity(thirdCapture)))
        assertTrue(CallDedupe.sameCall(CallDedupe.identity(secondCapture), CallDedupe.identity(thirdCapture)))
    }

    @Test
    fun cashNetFareAndGrossFareAreTheSameFare() {
        // 현금 콜은 카카오가 수수료 20%를 뺀 실수령(14,880)으로 띄운다 — 같은 18,600 콜이다.
        assertTrue(CallDedupe.faresMatch(18600, 14880))
        assertTrue(CallDedupe.faresMatch(14880, 18600))
        assertTrue(CallDedupe.faresMatch(16000, 12800))
        assertFalse(CallDedupe.faresMatch(18600, 16000))
    }

    @Test
    fun sameFingerprintAcrossGradesIsIrrelevant() {
        // 지문은 달라도(등급·주소가 달라서) 같은 콜로 판정한다.
        assertFalse(firstCapture.fp == secondCapture.fp)
        assertTrue(CallDedupe.sameCall(CallDedupe.identity(firstCapture), CallDedupe.identity(thirdCapture)))
    }

    @Test
    fun findReturnsTheAlreadyStoredCall() {
        val known = listOf(firstCapture, thirdCapture)
        val target = CallDedupe.identity(secondCapture)
        assertEquals(firstCapture.id, CallDedupe.findSameCall(known, target)?.id)
    }

    // ------------------------------------------------------ 다른 콜은 합치지 않는다

    @Test
    fun anotherDongIsAnotherCall() {
        // 1분(근접 창)이 지난 뒤 다른 동네·같은 요금 — 다른 콜이다.
        val other = call(base + 2 * 60_000L, origin = "강남구 역삼동", destination = "송파구 잠실동")
        assertFalse(CallDedupe.sameCall(CallDedupe.identity(firstCapture), CallDedupe.identity(other)))
    }

    // ------------------------------- 화면 다시 그리기로 주소가 갈린 같은 콜 (v1.0.20)

    /**
     * 실서버 `recent-calls` 2026-12-11 30분 데이터에서 같은 요금이 3~22초 간격으로 두 줄씩 쌓였다.
     * 화면 머리말(현재 동네)이 두 칸에 함께 잡히거나 한 칸이 비어 버리면 구·동 겹침으로는 갈라졌다.
     */
    @Test
    fun leakedDongInBothSlotsIsOneCall() {
        // 28,800P — 역삼동→만안구 안양동 / 구의제1동→구의제1동 (3초)
        val a = call(base, fare = 28800, origin = "역삼동", destination = "만안구 안양동")
        val b = call(base + 3_000L, fare = 28800, origin = "구의제1동", destination = "구의제1동")
        assertTrue(CallDedupe.sameCall(CallDedupe.identity(a), CallDedupe.identity(b)))
    }

    @Test
    fun emptyDestinationInTheNearWindowIsOneCall() {
        // 20,000P — 여의도동→(빈값) / 삼성동→(빈값) (14초)
        val a = call(base, fare = 20000, origin = "영등포구 여의도동", destination = "")
        val b = call(base + 14_000L, fare = 20000, origin = "강남구 삼성동", destination = "")
        assertTrue(CallDedupe.sameCall(CallDedupe.identity(a), CallDedupe.identity(b)))
    }

    @Test
    fun shiftedAddressesSharingADongInTheNearWindowAreOneCall() {
        // 43,200P — 역삼동→포천시 / 포천시→구의제1동 (22초)
        val a = call(base, fare = 43200, origin = "역삼동", destination = "포천시")
        val b = call(base + 22_000L, fare = 43200, origin = "포천시", destination = "구의제1동")
        assertTrue(CallDedupe.sameCall(CallDedupe.identity(a), CallDedupe.identity(b)))
    }

    /** 1분이 지난 뒤에는 예전처럼 주소 증거를 더 엄하게 본다 — 진짜 다른 콜을 합치지 않게. */
    @Test
    fun differentDongAfterTheNearWindowStaysSeparate() {
        val a = call(base, fare = 20000, origin = "영등포구 여의도동", destination = "")
        val b = call(base + 2 * 60_000L, fare = 20000, origin = "강남구 삼성동", destination = "")
        assertFalse(CallDedupe.sameCall(CallDedupe.identity(a), CallDedupe.identity(b)))
    }

    @Test
    fun anotherFareIsAnotherCall() {
        val other = call(base + 60_000L, fare = 24000, origin = "중랑구 묵동", destination = "")
        assertFalse(CallDedupe.sameCall(CallDedupe.identity(firstCapture), CallDedupe.identity(other)))
    }

    @Test
    fun anotherAppIsAnotherCall() {
        val other = call(base + 60_000L, app = "tmap", origin = "중랑구 묵동", destination = "")
        assertFalse(CallDedupe.sameCall(CallDedupe.identity(firstCapture), CallDedupe.identity(other)))
    }

    @Test
    fun farApartInTimeIsAnotherCall() {
        val later = call(base + CallDedupe.WINDOW_MS + 1L, origin = "중랑구 묵동", destination = "")
        assertFalse(CallDedupe.sameCall(CallDedupe.identity(firstCapture), CallDedupe.identity(later)))
    }

    /**
     * 같은 동네에 같은 요금 콜이 연달아 뜨는 일은 실제로 있다 — 둘 다 주소가 온전히 읽혔고
     * 서로 다른 곳이면 다른 콜로 남긴다(진짜 콜 알림을 합쳐 놓치지 않도록).
     */
    @Test
    fun twoFullyReadDifferentCallsInTheSameDongStaySeparate() {
        val a = call(base, origin = "중랑구 묵동 먹골역 7번출구", destination = "중랑구 묵동 소망어린이공원")
        val b = call(base + 40_000L, origin = "중랑구 묵동 신내역 1번출구", destination = "중랑구 상봉동 망우역")
        assertFalse(CallDedupe.sameCall(CallDedupe.identity(a), CallDedupe.identity(b)))
    }

    @Test
    fun sameAddressWrittenDifferentlyIsOneCall() {
        val a = call(base, origin = "서울 중랑구 묵동 아름드리치과의원", destination = "중랑구 묵동 소망어린이공원")
        val b = call(base + 30_000L, origin = "중랑구 묵동 아름드리치과의원", destination = "중랑구 묵동 소망어린이공원")
        assertTrue(CallDedupe.sameCall(CallDedupe.identity(a), CallDedupe.identity(b)))
    }

    // ------------------------------------------------------------------ 주소 · 요금

    @Test
    fun placesSkipsStatusWords() {
        assertEquals(setOf("중랑구", "묵동"), CallDedupe.places("내 반경 500m · 중랑구 묵동"))
        assertTrue(CallDedupe.places("동 수집 대기").isEmpty())
        assertTrue(CallDedupe.places("도착지 확인 중").isEmpty())
        assertTrue(CallDedupe.places("자동 결제").isEmpty())
    }

    @Test
    fun placeholdersAreNotAddresses() {
        assertTrue(CallDedupe.needsFill(""))
        assertTrue(CallDedupe.needsFill("도착지 확인 중"))
        assertTrue(CallDedupe.needsFill("동 수집 대기"))
        assertFalse(CallDedupe.needsFill("서울 중랑구 묵동 아름드리치과의원"))
    }

    // ------------------------------------------------------------------ 값 채우기

    @Test
    fun enrichFillsOnlyTheEmptyFields() {
        val merged = CallDedupe.enrich(firstCapture, thirdCapture)
        assertEquals("중랑구 묵동", merged.origin)   // 첫 줄에 있던 값 그대로
        assertEquals("중랑구 묵동", merged.destination) // `도착지 확인 중` → 실제 동네
        assertEquals("rec", merged.type)             // 처음 잡힌 등급 유지
        assertEquals(18600, merged.fare)
        assertEquals(firstCapture.id, merged.id)
    }

    @Test
    fun enrichKeepsTheRecordWhenNothingIsBetter() {
        val same = CallDedupe.enrich(firstCapture, call(base + 10_000L, origin = "", destination = "도착지 확인 중"))
        assertEquals(firstCapture, same)
    }

    @Test
    fun nullWhenNoEarlierCallMatches() {
        assertNull(CallDedupe.findSameCall(emptyList(), CallDedupe.identity(firstCapture)))
        assertNotNull(CallDedupe.findSameCall(listOf(firstCapture), CallDedupe.identity(secondCapture)))
    }
}
