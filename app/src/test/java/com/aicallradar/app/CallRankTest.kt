package com.aicallradar.app

import com.aicallradar.app.data.CallRank
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 수신 순위 자리 — 지금은 서버 순위가 없어 '—' 이고, 서버가 기기 수·순서를 주면
 * '단독' 또는 'N명 중 K순위' 로 바뀐다. **숫자를 지어내지 않는 것**이 이 테스트의 핵심이다.
 */
class CallRankTest {

    @Test
    fun unknownRankShowsDashNotAFakeNumber() {
        val rank = CallRank.UNKNOWN
        assertFalse(rank.known)
        assertEquals("순서 —", rank.label())
        assertEquals("최근 수신 순서(추정) · 표본 없음", rank.describe())
    }

    @Test
    fun soloCallShowsSingle() {
        val rank = CallRank(peers = 1, position = 1)
        assertTrue(rank.known)
        assertEquals("단독", rank.label())
        assertEquals("단독 수신 · 표본 1대", rank.describe())
    }

    @Test
    fun sharedCallShowsPeerCountAndPosition() {
        val rank = CallRank(peers = 3, position = 2)
        assertEquals("3명 중 2번째", rank.label())
        assertEquals("표본 3대 중 2번째 수신(추정)", rank.describe())
    }

    @Test
    fun halfUnknownIsTreatedAsUnknown() {
        // 기기 수만 알고 순서를 모르면 순위를 표시하지 않는다.
        assertFalse(CallRank(peers = 3, position = null).known)
        assertFalse(CallRank(peers = null, position = 1).known)
        assertEquals("순서 —", CallRank(peers = 3, position = null).label())
    }
}
