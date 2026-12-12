package com.aicallradar.app

import com.aicallradar.app.data.CallRecord
import com.aicallradar.app.data.FloatingBarText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 📱 플로팅 바 한 줄 — 켜 둔 앱만 최근 30분 앱별 건수로 보이고, 동네는 지금 동네(없으면 현위치).
 */
class FloatingBarTextTest {

    private val now = 1_800_000_000_000L

    private val all = setOf("kakao", "tmap", "colma", "logi")

    private fun call(app: String, at: Long = now - 60_000L) = CallRecord(
        id = "call-$app-$at",
        receivedAt = at,
        eventAt = at,
        pkg = "pkg",
        app = app,
        type = "normal",
        origin = "역삼역",
        destination = "강남역",
        fare = 13000,
        isCash = true,
        netFare = 10400,
        badges = emptyList(),
        fp = "fp",
        zoneId = "yeoksam",
        raw = ""
    )

    // ---------------------------------------------------------- 앱별 건수

    @Test
    fun `네 앱을 다 켜 두면 네 앱이 순서대로 나온다`() {
        val records = listOf(call("kakao"), call("kakao"), call("tmap"))
        val counts = FloatingBarText.counts(records, all, now)
        assertEquals("카 2 · 티 1 · 콜 0 · 로 0", FloatingBarText.appCountsText(all, counts))
    }

    @Test
    fun `카카오만 켜 두면 카카오만 나온다`() {
        val enabled = setOf("kakao")
        val records = listOf(call("kakao"), call("kakao"), call("logi"))
        val counts = FloatingBarText.counts(records, enabled, now)
        assertEquals("카 2", FloatingBarText.appCountsText(enabled, counts))
    }

    @Test
    fun `카카오와 로지만 켜 두면 그 둘만 나온다`() {
        val enabled = setOf("kakao", "logi")
        val records = listOf(call("kakao"), call("kakao"), call("logi"), call("tmap"))
        val counts = FloatingBarText.counts(records, enabled, now)
        // 순서는 켠 순서가 아니라 늘 카 · 티 · 콜 · 로 순서다.
        assertEquals("카 2 · 로 1", FloatingBarText.appCountsText(enabled, counts))
    }

    @Test
    fun `아무 앱도 안 켜져 있으면 켜진 앱 없음`() {
        val counts = FloatingBarText.counts(listOf(call("kakao")), emptySet(), now)
        assertTrue(counts.isEmpty())
        assertEquals("켜진 앱 없음", FloatingBarText.appCountsText(emptySet(), counts))
    }

    @Test
    fun `꺼 둔 앱의 콜은 세지 않는다`() {
        val enabled = setOf("tmap")
        val records = listOf(call("kakao"), call("kakao"), call("tmap"))
        val counts = FloatingBarText.counts(records, enabled, now)
        assertEquals(mapOf("tmap" to 1), counts)
    }

    /** 2026-12-10 사용자 확정 — 플로팅 바 집계 창은 최근 30분. */
    @Test
    fun `집계 창은 30분이고 그보다 오래된 콜은 세지 않는다`() {
        assertEquals(30L * 60L * 1000L, FloatingBarText.WINDOW_MS)
        assertEquals("30분", FloatingBarText.WINDOW_LABEL)
        val records = listOf(
            call("kakao", at = now - 1L * 60_000L),
            call("kakao", at = now - 29L * 60_000L),
            call("kakao", at = now - 30L * 60_000L), // 경계값은 포함
            call("kakao", at = now - 31L * 60_000L),
            call("kakao", at = now - 90L * 60_000L)
        )
        val counts = FloatingBarText.counts(records, setOf("kakao"), now)
        assertEquals(3, counts["kakao"] ?: -1)
    }

    @Test
    fun `모르는 앱의 콜은 무시한다`() {
        val enabled = setOf("kakao")
        val records = listOf(call("kakao"), call("unknown"), call(""))
        val counts = FloatingBarText.counts(records, enabled, now)
        assertEquals(mapOf("kakao" to 1), counts)
    }

    @Test
    fun `한 글자 이름은 카 티 콜 로`() {
        assertEquals("카", FloatingBarText.shortName("kakao"))
        assertEquals("티", FloatingBarText.shortName("tmap"))
        assertEquals("콜", FloatingBarText.shortName("colma"))
        assertEquals("로", FloatingBarText.shortName("logi"))
        assertEquals("", FloatingBarText.shortName("unknown"))
    }

    // ------------------------------------------------------------ 한 줄 문구

    @Test
    fun `한 줄 문구는 동네 반경 최근 30분 앱별 건수 등급 순서다`() {
        val counts = FloatingBarText.counts(listOf(call("kakao"), call("kakao"), call("tmap")), all, now)
        assertEquals(
            "📍 대치4동 · 🔥 500m 최근 30분 카 2 · 티 1 · 콜 0 · 로 0 · 무료 체험",
            FloatingBarText.label("대치4동", all, counts, radius = "500m", tier = "무료 체험")
        )
    }

    @Test
    fun `카카오만 켜 두면 앱별 자리에 카카오 하나만 들어간다`() {
        val enabled = setOf("kakao")
        val counts = FloatingBarText.counts(listOf(call("kakao"), call("kakao")), enabled, now)
        assertEquals(
            "📍 역삼동 · 🔥 1km 최근 30분 카 2 · 지인 무료",
            FloatingBarText.label("역삼동", enabled, counts, radius = "1km", tier = "지인 무료")
        )
    }

    @Test
    fun `AI 예상 순위 단계는 앱별 건수 뒤 등급 앞에 들어간다`() {
        val counts = FloatingBarText.counts(listOf(call("kakao")), setOf("kakao"), now)
        assertEquals(
            "📍 대치4동 · 🔥 500m 최근 30분 카 1 · 최상위권 · 무료 체험",
            FloatingBarText.label("대치4동", setOf("kakao"), counts, radius = "500m",
                tier = "무료 체험", rankTier = "최상위권")
        )
        // 단계를 아직 모르면 그 자리만 빠진다(숫자로 대신 채우지 않는다).
        assertEquals(
            "📍 대치4동 · 🔥 500m 최근 30분 카 1 · 무료 체험",
            FloatingBarText.label("대치4동", setOf("kakao"), counts, radius = "500m", tier = "무료 체험")
        )
    }

    @Test
    fun `반경과 등급이 없으면 그 자리만 빠진다`() {
        val counts = FloatingBarText.counts(listOf(call("logi")), setOf("logi"), now)
        assertEquals("📍 현위치 최근 30분 로 1", FloatingBarText.label(null, setOf("logi"), counts))
    }

    @Test
    fun `동네를 모르면 현위치로 뜨고 켜진 앱 없음도 함께 뜬다`() {
        assertEquals(
            "📍 현위치 최근 30분 카 0 · 로 0",
            FloatingBarText.label(null, setOf("kakao", "logi"), emptyMap())
        )
        assertEquals(
            "📍 현위치 최근 30분 켜진 앱 없음",
            FloatingBarText.label("", emptySet(), emptyMap())
        )
    }

    @Test
    fun `지금 동네가 없으면 마지막으로 찾아 둔 동네를 쓴다`() {
        assertEquals("역삼동", FloatingBarText.dongOrDefault(null, "역삼동"))
        assertEquals("역삼동", FloatingBarText.dongOrDefault("  ", "역삼동"))
        assertEquals("삼성동", FloatingBarText.dongOrDefault("삼성동", "역삼동"))
        assertEquals("현위치", FloatingBarText.dongOrDefault(null, null))
    }
}
