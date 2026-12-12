package com.aicallradar.app

import com.aicallradar.app.data.RankTier
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * AI 예상 순위 4단계 (v1.0.35) — 숫자 대신 `최상위권·상위권·중위권·하위권`.
 *
 * 사용자 확정 기준: 순번 1~2 / 3~4 / 5~7 / 8~ , 앞선 비율 70%↑ / 40~69% / 15~39% / 15%↓.
 * 두 기준이 갈리면 더 보수적인 쪽을 쓴다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RankTierTest {

    @Test
    fun `순번만으로 네 단계를 가른다`() {
        assertEquals(RankTier.TOP, RankTier.byRank(1))
        assertEquals(RankTier.TOP, RankTier.byRank(2))
        assertEquals(RankTier.HIGH, RankTier.byRank(3))
        assertEquals(RankTier.HIGH, RankTier.byRank(4))
        assertEquals(RankTier.MID, RankTier.byRank(5))
        assertEquals(RankTier.MID, RankTier.byRank(7))
        assertEquals(RankTier.LOW, RankTier.byRank(8))
        assertEquals(RankTier.LOW, RankTier.byRank(50))
        assertEquals(RankTier.LOW, RankTier.byRank(0))   // 오픈 대기
        assertEquals(RankTier.LOW, RankTier.byRank(-1))
    }

    @Test
    fun `말과 색은 사용자가 정한 네 가지 그대로다`() {
        assertEquals("최상위권", RankTier.TOP.label)
        assertEquals("상위권", RankTier.HIGH.label)
        assertEquals("중위권", RankTier.MID.label)
        assertEquals("하위권", RankTier.LOW.label)
        assertEquals("#34D399", RankTier.TOP.colorHex)   // 초록
        assertEquals("#38BDF8", RankTier.HIGH.colorHex)  // 하늘
        assertEquals("#FBBF24", RankTier.MID.colorHex)   // 노랑
        assertEquals("#94A3B8", RankTier.LOW.colorHex)   // 회색
    }

    @Test
    fun `기기가 많으면 비율이 나쁜 쪽을 따라간다`() {
        // 2위라도 기기 10대면 앞선 비율 90% — 최상위권
        assertEquals(RankTier.TOP, RankTier.of(2, 10))
        // 2위인데 기기가 3대뿐이면 비율 67% — 상위권(순번만 보면 최상위권이지만 보수적으로)
        assertEquals(RankTier.HIGH, RankTier.of(2, 3))
        // 3위·기기 10대 → 비율 80%지만 순번이 상위권이라 상위권
        assertEquals(RankTier.HIGH, RankTier.of(3, 10))
        // 5위·기기 20대 → 비율 80%, 순번은 중위권 — 보수적으로 중위권
        assertEquals(RankTier.MID, RankTier.of(5, 20))
        // 8위는 기기가 아무리 많아도 하위권(순번 기준) — 비율 65%여도 보수적으로 하위권
        assertEquals(RankTier.LOW, RankTier.of(8, 20))
    }

    @Test
    fun `비율이 낮으면 순번이 좋아도 낮은 단계로 본다`() {
        // 기기 20대에서 15위 → 비율 30% → 중위권, 순번은 하위권 → 보수적으로 하위권
        assertEquals(RankTier.LOW, RankTier.of(15, 20))
        // 기기 7대에서 4위 → 비율 57% → 상위권, 순번도 상위권
        assertEquals(RankTier.HIGH, RankTier.of(4, 7))
        // 기기 1대면 순번 1위 — 최상위권
        assertEquals(RankTier.TOP, RankTier.of(1, 1))
    }

    @Test
    fun `서버 요약의 near 로 단계를 만든다`() {
        // 기기 2대에서 2위 = 앞선 비율 50% — 순번만 보면 최상위권이지만 보수적으로 상위권
        val near = JSONObject("""{"calls_10m":4,"drivers_10m":2}""")
        assertEquals(RankTier.HIGH, RankTier.fromSummary(near))
        // 기기 1대 = 1위 — 최상위권
        val alone = JSONObject("""{"calls_10m":3,"drivers_10m":1}""")
        assertEquals(RankTier.TOP, RankTier.fromSummary(alone))
        val busy = JSONObject("""{"calls_10m":12,"drivers_10m":9}""")
        assertEquals(RankTier.LOW, RankTier.fromSummary(busy))
    }

    @Test
    fun `수집 대기는 하위권이고 요약이 없으면 아무것도 보이지 않는다`() {
        val idle = JSONObject("""{"calls_10m":0,"drivers_10m":0}""")
        assertEquals(RankTier.LOW, RankTier.fromSummary(idle))
        assertEquals(RankTier.LOW, RankTier.waiting())
        assertNull(RankTier.fromSummary(null))
        assertEquals("", RankTier.labelOf(null))
        assertEquals("중위권", RankTier.labelOf(RankTier.MID))
    }
}
