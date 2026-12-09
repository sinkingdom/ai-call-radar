package com.aicallradar.app

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.aicallradar.app.data.DrivingLogRepository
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
 * 레이더 첫 화면의 상단은 헤더(제목·PRO 뱃지·⚙️)와 얇은 경고 배너뿐이다.
 *
 * 예전의 '오늘 순수익 / 콜 건수 / 감시 상태 / 동네·반경 / 15분 건수' 두 줄 요약 바는
 * 웹의 첫 통합 카드(현재 동네·반경 + 실수신 순번(추정) + 추천 스팟)와 겹쳐서 없앴다.
 * 오늘 순수익은 운행일지 탭에 그대로 있다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivityHeaderTest {

    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        app.getSharedPreferences("aicall_trial", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("aicall_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        DrivingLogRepository.resetForTest(app)
    }

    private fun launch(): Activity =
        Robolectric.buildActivity(MainActivity::class.java).setup().get()

    private fun text(activity: Activity, id: Int): String =
        (activity.findViewById<TextView>(id).text ?: "").toString()

    /** 상단에 수익·감시·동네 요약 박스가 남아 있지 않다(웹 통합 카드 하나로 일원화). */
    @Test
    fun earningsAndStatusBoxesAreGoneFromTheHeader() {
        val activity = launch()
        for (id in listOf("hudToday", "tvTodayNet", "tvToday", "tvWatchStatus", "tvZoneName", "tvZoneDesc")) {
            assertEquals(id, 0, activity.resources.getIdentifier(id, "id", activity.packageName))
        }
    }

    /** 헤더는 제목·PRO 뱃지·⚙️ 만 남고, 화면 어디에도 '오늘 순수익'을 다시 쓰지 않는다. */
    @Test
    fun headerKeepsTitleProBadgeAndSettings() {
        val activity = launch()
        assertNotNull(activity.findViewById<View>(R.id.tvTier))
        assertEquals("PRO 무료 체험 D-7", text(activity, R.id.tvTier))
        assertNotNull(activity.findViewById<View>(R.id.btnSettings))
        assertTrue(containsText(activity.findViewById(R.id.rootMain), "AI 콜레이더"))
        assertFalse(containsText(activity.findViewById(R.id.rootMain), "오늘 순수익"))
    }

    /** 권한이 빠졌을 때는 얇은 배너 한 줄이 무엇이 꺼졌는지 알려 준다. */
    @Test
    fun thinBannerNamesThePermissionThatIsOff() {
        val activity = launch()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.permBanner).visibility)
        val banner = text(activity, R.id.tvPermBanner)
        assertTrue(banner, banner.startsWith("권한 설정이 필요해요"))
        assertTrue(banner, banner.contains("위치"))
        assertTrue(banner, banner.endsWith("켜기 →"))
    }

    private fun containsText(root: View, needle: String): Boolean {
        if (root is TextView && root.text.contains(needle)) return true
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                if (containsText(root.getChildAt(i), needle)) return true
            }
        }
        return false
    }
}
