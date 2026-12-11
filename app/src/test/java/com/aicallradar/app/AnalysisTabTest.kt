package com.aicallradar.app

import android.app.Activity
import android.view.View
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * 📊 구역 분석 — 메인 4번째 탭 (v1.0.29).
 *
 * 사용자 확정(2026-12-12): "따로 탭을 만들어서 지도를 띄워 놓고, 구역 구역을 원으로 묶어서
 * 그 구역을 누르면 하단에 시간대별로 콜이 어떤 게 떴는지, 몇 개씩 떴는지가 나오는 거지."
 *
 * 앱은 8082 의 `?view=analysis` 화면을 WebView 로 열고, 내 좌표를 함께 넘긴다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AnalysisTabTest {

    private fun launch(): Activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()

    @Test
    fun fourthTabIsTheZoneAnalysisTab() {
        val activity = launch()
        val tab = activity.findViewById<TextView>(R.id.tabAnalysis)
        assertNotNull(tab)
        assertTrue(tab.text.toString(), tab.text.contains("분석"))
        assertEquals(View.GONE, activity.findViewById<View>(R.id.pageAnalysis).visibility)
    }

    @Test
    fun tappingTheAnalysisTabShowsItsPageOnly() {
        val activity = launch()
        activity.findViewById<View>(R.id.tabAnalysis).performClick()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.pageAnalysis).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.pageRadar).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.pageCalls).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.pageLog).visibility)
    }

    @Test
    fun analysisPageOpensTheZoneViewOnTheServer() {
        val activity = launch()
        activity.findViewById<View>(R.id.tabAnalysis).performClick()
        val web = activity.findViewById<android.webkit.WebView>(R.id.analysisWeb)
        val url = Shadows.shadowOf(web).lastLoadedUrl ?: ""
        assertTrue(url, url.contains("view=analysis"))
        assertTrue(url, url.contains("/?"))
    }

    @Test
    fun goingBackToRadarHidesTheAnalysisPage() {
        val activity = launch()
        activity.findViewById<View>(R.id.tabAnalysis).performClick()
        activity.findViewById<View>(R.id.tabRadar).performClick()
        assertEquals(View.GONE, activity.findViewById<View>(R.id.pageAnalysis).visibility)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.pageRadar).visibility)
    }
}
