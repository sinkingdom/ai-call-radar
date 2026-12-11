package com.aicallradar.app

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.aicallradar.app.data.CallLogStore
import com.aicallradar.app.data.CallRecord
import com.aicallradar.app.data.Money
import com.aicallradar.app.data.ShiftClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * 각 줄에 등급 색 배지·출발→도착·요금·최근 수신 순서 자리(지금은 '순서 —')가 있어야 한다.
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
        badges: List<String> = emptyList(),
        eta: Int? = null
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
        raw = "",
        etaMin = eta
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
        // 근무일은 08:00 에 바뀐다 — 08:00~08:40 사이에 돌리면 `now - 40분` 이 전날 근무일로 넘어가
        // `이번 근무일 3건` 이 2건이 된다(실행 시각에 따라 깨지는 테스트). 가장 오래된 콜을 근무일 안으로 당긴다.
        val oldest = maxOf(now - 40 * 60_000L, ShiftClock.shiftStartMs(ShiftClock.shiftDate(now)) + 60_000L)
        // 오래된 것부터 넣는다 — 화면은 최신이 위로 와야 한다.
        CallLogStore.append(app, record(oldest, "normal", "역삼역", "강남역", 13000, cash = true))
        CallLogStore.append(app, record(now - 12 * 60_000L, "vip", "삼성역", "판교", 35000))
        CallLogStore.append(app, record(now - 2 * 60_000L, "rec", "선릉역", "잠실", 22000))

        val activity = launch()
        activity.findViewById<View>(R.id.tabCalls).performClick()

        val summary = text(activity, R.id.tvCallsSummary)
        assertTrue(summary, summary.contains("전체 3건"))
        assertTrue(summary, summary.contains("이번 근무일 3건"))
        assertEquals(View.GONE, activity.findViewById<View>(R.id.tvCallsEmpty).visibility)

        val list = activity.findViewById<LinearLayout>(R.id.callsList)
        assertTrue(list.childCount >= 3)

        // 최신 콜(추천가 · 선릉역 → 잠실)이 목록에 있고, 요금은 P 로 표기된다.
        assertTrue("최신 콜 경로", hasText(list, "선릉역 → 잠실"))
        assertTrue("최신 콜 요금", hasText(list, "22,000P"))
        // 가장 먼저 들어온 콜은 현금이라 '원' 으로 표기된다.
        assertTrue("현금 콜 요금", hasText(list, "13,000원"))
        // 최근 수신 순서 자리는 서버 집계 전이라 '순서 —' 로 비어 있다(가짜 숫자 없음).
        assertTrue("수신 순서 자리", hasText(list, "순서 —"))
        // 카카오T·티맵은 P, 콜마너·로지는 원 — 같은 금액이라도 앱마다 단위가 다르다.
        assertTrue("티맵 P", Money.text("tmap", 9000) == "9,000P")
        assertTrue("콜마너 원", Money.text("colma", 12000) == "12,000원")
        assertTrue("로지 원", Money.text("logi", 12000) == "12,000원")
        assertTrue("카카오 현금", Money.text("kakao", 9000, cash = true) == "9,000원")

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

    /** 상단은 제목·건수·필터뿐 — 5분을 누르면 그 구간 콜만 남고 요약도 바뀐다. */
    @Test
    fun timeFilterChipsNarrowTheListAndTheSummary() {
        val now = System.currentTimeMillis()
        CallLogStore.append(app, record(now - 40 * 60_000L, "normal", "역삼역", "강남역", 13000, cash = true))
        CallLogStore.append(app, record(now - 12 * 60_000L, "vip", "삼성역", "판교", 35000))
        CallLogStore.append(app, record(now - 2 * 60_000L, "rec", "선릉역", "잠실", 22000))

        val activity = launch()
        activity.findViewById<View>(R.id.tabCalls).performClick()

        val filter = activity.findViewById<ViewGroup>(R.id.callsFilter)
        val labels = (0 until filter.childCount).map { (filter.getChildAt(it) as TextView).text.toString() }
        assertEquals(listOf("5분", "10분", "30분", "전체"), labels)

        clickChip(activity, "5분")
        val summary = text(activity, R.id.tvCallsSummary)
        assertTrue(summary, summary.contains("최근 5분 1건"))
        assertTrue(summary, summary.contains("전체 3건"))

        val list = activity.findViewById<LinearLayout>(R.id.callsList)
        assertTrue("5분 안 콜", hasText(list, "선릉역 → 잠실"))
        assertFalse("5분 밖 콜", hasText(list, "삼성역 → 판교"))
        assertFalse("5분 밖 콜", hasText(list, "역삼역 → 강남역"))

        // 30분으로 늘리면 12분 전 콜이 돌아오고, 40분 전 콜은 여전히 빠진다.
        clickChip(activity, "30분")
        assertTrue(hasText(list, "삼성역 → 판교"))
        assertFalse(hasText(list, "역삼역 → 강남역"))

        // 전체를 누르면 모두 돌아온다.
        clickChip(activity, "전체")
        assertTrue(hasText(list, "역삼역 → 강남역"))
        assertTrue(text(activity, R.id.tvCallsSummary).contains("전체 3건"))
    }

    private fun clickEtaChip(activity: Activity, label: String) {
        val filter = activity.findViewById<ViewGroup>(R.id.callsEtaFilter)
        for (i in 0 until filter.childCount) {
            val child = filter.getChildAt(i)
            if (child is TextView && child.text.toString() == label) {
                child.performClick()
                return
            }
        }
        throw AssertionError("$label 운행 시간 칩이 없습니다")
    }

    private fun clickChip(activity: Activity, label: String) {
        val filter = activity.findViewById<ViewGroup>(R.id.callsFilter)
        for (i in 0 until filter.childCount) {
            val child = filter.getChildAt(i)
            if (child is TextView && child.text.toString() == label) {
                child.performClick()
                return
            }
        }
        throw AssertionError("$label 칩이 없습니다")
    }

    private fun collectText(root: View, out: StringBuilder) {
        if (root is TextView) out.append(root.text ?: "").append(' ')
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) collectText(root.getChildAt(i), out)
        }
    }

    /** v1.0.24 — 콜 카드의 `약 32분 운행` 을 줄에 보여 주고, 운행 시간 칩으로 그 구간만 거른다. */
    @Test
    fun etaChipsFilterByRunMinutesAndTheRowShowsTheEta() {
        val now = System.currentTimeMillis()
        CallLogStore.append(app, record(now - 20 * 60_000L, "normal", "역삼역", "강남역", 9000, eta = 9))
        CallLogStore.append(app, record(now - 10 * 60_000L, "normal", "삼성역", "판교", 32000, eta = 32))
        CallLogStore.append(app, record(now - 2 * 60_000L, "normal", "선릉역", "수원", 87000, eta = 87))

        val activity = launch()
        activity.findViewById<View>(R.id.tabCalls).performClick()

        val cats = activity.findViewById<ViewGroup>(R.id.callsEtaFilter)
        val labels = (0 until cats.childCount).map { (cats.getChildAt(it) as TextView).text.toString() }
        assertEquals(listOf("전체", "⚡삥 10분↓", "🏃단거리 11~20", "🚗중거리 21~39", "🛣장거리 40+"), labels)

        // 줄에 약 32분 운행 · 중거리가 보인다
        val list = activity.findViewById<LinearLayout>(R.id.callsList)
        assertTrue(hasText(list, "약 32분 운행 · 중거리"))

        clickEtaChip(activity, "⚡삥 10분↓")
        assertTrue("삥 콜", hasText(list, "역삼역 → 강남역"))
        assertFalse("삥 밖", hasText(list, "삼성역 → 판교"))
        assertFalse("삥 밖", hasText(list, "선릉역 → 수원"))

        clickEtaChip(activity, "🛣장거리 40+")
        assertTrue("장거리 콜", hasText(list, "선릉역 → 수원"))
        assertFalse("장거리 밖", hasText(list, "역삼역 → 강남역"))
        assertTrue("장거리 표시", hasText(list, "약 87분 운행 · 장거리"))

        clickEtaChip(activity, "전체")
        assertTrue("전체로 돌아오면 삥도 보인다", hasText(list, "역삼역 → 강남역"))
    }
}
