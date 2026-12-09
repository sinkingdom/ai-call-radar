package com.aicallradar.app

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.aicallradar.app.data.CallLogStore
import com.aicallradar.app.data.CallRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 📥 내 수신 콜 — 메인 3탭 중 두 번째. 내 폰이 포착한 콜이 최신순으로 줄지어 보이고,
 * 각 줄에 등급 색 배지·출발→도착·요금·순위 자리(지금은 —)가 있어야 한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CallsPanelTest {

    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    fun reset() {
        CallLogStore.resetForTest(app)
    }

    private fun record(
        at: Long,
        type: String,
        origin: String,
        destination: String,
        fare: Int,
        cash: Boolean = false,
        badges: List<String> = emptyList()
    ) = CallRecord(
        id = "call-$at",
        receivedAt = at,
        eventAt = at,
        pkg = "com.kakao.taxi.driver",
        app = "kakao",
        type = type,
        origin = origin,
        destination = destination,
        fare = fare,
        isCash = cash,
        netFare = if (cash) (fare * 0.8).toInt() else fare,
        badges = badges,
        fp = "fp-$at",
        zoneId = "yeoksam",
        raw = ""
    )

    private fun launch(): Activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()

    private fun text(activity: Activity, id: Int): String =
        (activity.findViewById<TextView>(id).text ?: "").toString()

    /** 뷰 트리 어디든 해당 글자를 가진 TextView 가 있는지. */
    private fun hasText(root: View, needle: String): Boolean {
        if (root is TextView && root.text?.toString()?.contains(needle) == true) return true
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                if (hasText(root.getChildAt(i), needle)) return true
            }
        }
        return false
    }

    @Test
    fun callsTabIsPartOfTheMainScreen() {
        val activity = launch()
        val tabCalls = activity.findViewById<TextView>(R.id.tabCalls)
        assertNotNull(tabCalls)
        assertTrue(tabCalls.text.contains("수신 콜"))
        // 지도가 첫 화면이고 수신 콜 탭은 그때는 가려져 있다
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.pageRadar).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.pageCalls).visibility)
    }

    @Test
    fun tappingTheTabShowsTheMyCallsPage() {
        val activity = launch()
        activity.findViewById<View>(R.id.tabCalls).performClick()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.pageCalls).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.pageRadar).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.pageLog).visibility)
    }

    @Test
    fun receivedCallsAreListedNewestFirstWithRouteFareAndRankSlot() {
        val now = System.currentTimeMillis()
        // 오래된 것부터 넣는다 — 화면은 최신이 위로 와야 한다.
        CallLogStore.append(app, record(now - 40 * 60_000L, "normal", "역삼역", "강남역", 13000, cash = true))
        CallLogStore.append(app, record(now - 12 * 60_000L, "vip", "삼성역", "판교", 35000))
        CallLogStore.append(app, record(now - 2 * 60_000L, "rec", "선릉역", "잠실", 22000))

        val activity = launch()
        activity.findViewById<View>(R.id.tabCalls).performClick()

        val summary = text(activity, R.id.tvCallsSummary)
        assertTrue(summary, summary.contains("최근 15분 2건"))
        assertTrue(summary, summary.contains("전체 3건"))
        assertEquals(View.GONE, activity.findViewById<View>(R.id.tvCallsEmpty).visibility)

        val list = activity.findViewById<LinearLayout>(R.id.callsList)
        assertTrue(list.childCount >= 3)

        // 최신 콜(추천가 · 선릉역 → 잠실)이 목록에 있고, 요금은 P 로 표기된다.
        assertTrue("최신 콜 경로", hasText(list, "선릉역 → 잠실"))
        assertTrue("최신 콜 요금", hasText(list, "22,000P"))
        // 가장 먼저 들어온 콜은 현금이라 '원' 으로 표기된다.
        assertTrue("현금 콜 요금", hasText(list, "13,000원"))
        // 순위 자리는 서버 집계 전이라 '—' 로 비어 있다(가짜 숫자 없음).
        assertTrue("순위 자리", hasText(list, "—"))

        // 최신이 위: 목록을 위에서 아래로 읽으면 선릉 → 삼성 → 역삼 순서다.
        val all = StringBuilder()
        collectText(list, all)
        val order = all.toString()
        val a = order.indexOf("선릉역")
        val b = order.indexOf("삼성역")
        val c = order.indexOf("역삼역")
        assertTrue("최신순 정렬: " + order, a in 0 until b && b < c)
    }

    @Test
    fun emptyStateExplainsThatNothingHasArrivedYet() {
        val activity = launch()
        activity.findViewById<View>(R.id.tabCalls).performClick()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.tvCallsEmpty).visibility)
        assertTrue(text(activity, R.id.tvCallsSummary).contains("전체 0건"))
    }

    private fun collectText(root: View, out: StringBuilder) {
        if (root is TextView) out.append(root.text ?: "").append(' ')
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) collectText(root.getChildAt(i), out)
        }
    }
}
