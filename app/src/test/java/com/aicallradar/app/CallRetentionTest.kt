package com.aicallradar.app

import android.content.Context
import com.aicallradar.app.data.CallLogStore
import com.aicallradar.app.data.CallRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 수신 콜 보관 기간 (v1.0.29).
 *
 * 구역·시간대 분석에서 '지난주 같은 날'(-7일)까지 보려면 기기 기록이 최소 14일은 남아야 한다.
 * 그래서 1,200건(짧으면 닷새치) → **30일 · 6,000건**으로 늘렸다. 기기 안에만 쌓인다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CallRetentionTest {

    private val app: Context get() = RuntimeEnvironment.getApplication()

    @Before
    fun reset() {
        CallLogStore.resetForTest(app)
    }

    private fun record(at: Long) = CallRecord(
        id = "call-$at",
        receivedAt = at,
        eventAt = at,
        pkg = "com.kakao.wheel.driver",
        app = "kakao",
        type = "normal",
        origin = "강남구 대치동",
        destination = "강남구 역삼동",
        fare = 15000,
        isCash = false,
        netFare = 15000,
        badges = emptyList(),
        fp = "fp-$at",
        zoneId = "daechi",
        raw = "",
        etaMin = 12
    )

    private val day = 24L * 60L * 60L * 1000L

    @Test
    fun keepsLastWeekSameDayInsideTheStore() {
        val now = System.currentTimeMillis()
        CallLogStore.append(app, record(now - 7 * day))     // 지난주 같은 요일
        CallLogStore.append(app, record(now - 2 * day))
        CallLogStore.append(app, record(now - 60_000L))
        val all = CallLogStore.recent(app, 100)
        assertEquals(3, all.size)
        assertTrue(all.any { it.receivedAt == now - 7 * day })
    }

    @Test
    fun dropsCallsOlderThanThirtyDays() {
        val now = System.currentTimeMillis()
        CallLogStore.append(app, record(now - 40 * day))
        CallLogStore.append(app, record(now - 20 * day))
        CallLogStore.append(app, record(now))
        val all = CallLogStore.recent(app, 100)
        assertEquals(2, all.size)
        assertTrue("40일 전 기록은 지운다", all.none { it.receivedAt == now - 40 * day })
        assertTrue("20일 전 기록은 남긴다", all.any { it.receivedAt == now - 20 * day })
    }

    @Test
    fun fileKeepsFarMoreThanTwelveHundredCalls() {
        val now = System.currentTimeMillis()
        // 하루 200건 × 10일 = 2,000건 — 옛 한도(1,200건)면 잘렸을 양이다.
        // 오래된 것부터 넣는다 — 저장소는 '방금 들어온 콜'을 맨 앞에 둔다.
        for (i in 1999 downTo 0) {
            CallLogStore.append(app, record(now - i * 6L * 60L * 1000L))
        }
        val all = CallLogStore.recent(app, 5000)
        assertEquals(2000, all.size)
        // 최신이 앞
        assertEquals(now, all.first().receivedAt)
    }
}
