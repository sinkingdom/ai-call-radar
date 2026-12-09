package com.aicallradar.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.TextView
import com.aicallradar.app.data.DrivingLogRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 실제 기기 없이 액티비티가 뜨고 PRO 배지·체험 기간 계산이 맞는지 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivitySmokeTest {

    private fun prefs() =
        RuntimeEnvironment.getApplication().getSharedPreferences("aicall_trial", Context.MODE_PRIVATE)

    @Before
    fun reset() {
        prefs().edit().clear().commit()
        DrivingLogRepository.resetForTest(RuntimeEnvironment.getApplication())
    }

    private fun launch(): Activity =
        Robolectric.buildActivity(MainActivity::class.java).setup().get()

    private fun launchSettings(): Activity =
        Robolectric.buildActivity(SettingsActivity::class.java).setup().get()

    private fun text(activity: Activity, id: Int): String =
        (activity.findViewById<TextView>(id).text ?: "").toString()

    @Test
    fun firstLaunchShowsTrialDaySeven() {
        val activity = launch()
        assertNotNull(activity.findViewById<TextView>(R.id.tvTier))
        assertEquals("PRO 무료 체험 D-7", text(activity, R.id.tvTier))
        val settings = launchSettings()
        assertTrue(text(settings, R.id.tvTierLine).contains("7일 남음"))
    }

    @Test
    fun trialEndsAfterSevenDays() {
        val eightDaysAgo = System.currentTimeMillis() - 8L * 24L * 60L * 60L * 1000L
        prefs().edit().putLong("trial_start_at", eightDaysAgo).commit()
        val activity = launch()
        assertEquals("BASIC (무료)", text(activity, R.id.tvTier))
    }

    @Test
    fun lastTrialDayShowsDayOne() {
        val sixAndHalfDaysAgo = System.currentTimeMillis() - (6L * 24L + 12L) * 60L * 60L * 1000L
        prefs().edit().putLong("trial_start_at", sixAndHalfDaysAgo).commit()
        val activity = launch()
        assertEquals("PRO 무료 체험 D-1", text(activity, R.id.tvTier))
    }

    @Test
    fun redeemedVipCodeShowsFriendPro() {
        prefs().edit()
            .putLong("trial_start_at", System.currentTimeMillis() - 30L * 24L * 60L * 60L * 1000L)
            .putString("vip_code", "ZERO-VIP")
            .putString("vip_verified", "local")
            .putString("vip_device", "aid-test")
            .commit()
        val activity = launch()
        assertEquals("PRO (지인 무료)", text(activity, R.id.tvTier))
        val settings = launchSettings()
        assertTrue(text(settings, R.id.tvTierDesc).contains("ZERO-VIP"))
    }

    @Test
    fun vipCodeOffersProEvenWhenTrialEnded() {
        prefs().edit().putLong("trial_start_at", System.currentTimeMillis() - 30L * 24L * 60L * 60L * 1000L).commit()
        val activity = launch()
        assertEquals("BASIC (무료)", text(activity, R.id.tvTier))
        // 코드 등록 UI 는 ⚙️ 설정 화면에 살아 있어야 한다
        assertNotNull(launchSettings().findViewById<TextView>(R.id.btnVip))
    }

    // ------------------------------------------------------------- 첫 화면 = 지도

    @Test
    fun firstScreenIsTheLiveMapWithBottomTabs() {
        val activity = launch()
        assertNotNull(activity.findViewById<View>(R.id.webView))
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.pageRadar).visibility)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.tabRadar).visibility)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.tabLog).visibility)
        assertNotNull(activity.findViewById<View>(R.id.btnSettings))
        assertNotNull(activity.findViewById<View>(R.id.tvTodayNet))
        assertNotNull(activity.findViewById<View>(R.id.tvWatchStatus))
    }

    @Test
    fun settingsScreenKeepsOnlyTheThingsADriverTurnsOn() {
        val settings = launchSettings()
        // 필수 권한 4종 · 플로팅 바 · PRO 코드만 남는다
        assertNotNull(settings.findViewById<View>(R.id.btnA11y))
        assertNotNull(settings.findViewById<View>(R.id.btnLoc))
        assertNotNull(settings.findViewById<View>(R.id.btnOverlay))
        assertNotNull(settings.findViewById<View>(R.id.btnNoti))
        assertNotNull(settings.findViewById<View>(R.id.swFloat))
        assertNotNull(settings.findViewById<View>(R.id.btnVip))
    }

    @Test
    fun serverPackageAndDeviceIdFieldsAreGone() {
        val settings = launchSettings()
        for (id in listOf("etServer", "etPackages", "tvDeviceId", "btnSaveServer", "btnSavePackages")) {
            assertEquals(0, settings.resources.getIdentifier(id, "id", settings.packageName))
        }
    }

    // ------------------------------------------------------------- 운행일지

    @Test
    fun radarTabIsShownFirstAndLogTabIsHidden() {
        val activity = launch()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.pageRadar).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.pageLog).visibility)
    }

    // --------------------------------------------------- 메인 3탭 (레이더·수신 콜·운행일지)

    @Test
    fun mainScreenHasThreeTabs() {
        val activity = launch()
        assertEquals("📡 500m 레이더", text(activity, R.id.tabRadar))
        assertEquals("📥 수신 콜", text(activity, R.id.tabCalls))
        assertEquals("📒 운행일지", text(activity, R.id.tabLog))
        assertEquals(View.GONE, activity.findViewById<View>(R.id.pageCalls).visibility)
    }

    // ------------------------------------------------------------- 약관·안내

    @Test
    fun settingsScreenHasAllFourLegalLinks() {
        val settings = launchSettings()
        for (id in listOf(R.id.btnGuide, R.id.btnTerms, R.id.btnPrivacy, R.id.btnLocTerms)) {
            assertNotNull(settings.findViewById<View>(id))
        }
    }

    @Test
    fun eachLegalLinkOpensItsPageOnTheServer() {
        val paths = mapOf(
            R.id.btnGuide to "/guide",
            R.id.btnTerms to "/terms",
            R.id.btnPrivacy to "/privacy",
            R.id.btnLocTerms to "/location-terms"
        )
        for ((id, path) in paths) {
            val settings = launchSettings()
            settings.findViewById<View>(id).performClick()
            val intent = shadowOf(settings).nextStartedActivity
            assertNotNull("$path 열기", intent)
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertTrue(intent.data.toString(), intent.data.toString().endsWith(path))
        }
    }

    @Test
    fun logbookTabStartsWithZeroEarnings() {
        val activity = launch()
        activity.findViewById<TextView>(R.id.tabLog).performClick()

        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.pageLog).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.pageRadar).visibility)
        assertEquals("0원", text(activity, R.id.tvLogNet))
        assertEquals("0건", text(activity, R.id.tvLogCount))
        assertTrue(text(activity, R.id.tvLogShift).contains("12:00 ~"))
        assertNotNull(activity.findViewById<View>(R.id.logCalendar))
        assertNotNull(activity.findViewById<View>(R.id.logAppCompare))
    }

    @Test
    fun logbookTabShowTodaysRideCount() {
        val activity = launch()
        activity.findViewById<TextView>(R.id.tabLog).performClick()
        val shift = text(activity, R.id.tvLogShift)
        assertTrue(shift.contains("기준 오늘"))
    }

    @Test
    fun logbookShowsTodaysNetEarnings() {
        val ctx = RuntimeEnvironment.getApplication()
        DrivingLogRepository.appendIfNew(
            ctx,
            com.aicallradar.app.data.RideEntry(
                id = "smoke-1",
                acceptedAt = System.currentTimeMillis(),
                app = "kakao",
                origin = "역삼동",
                destination = "판교",
                fare = 30000,
                tip = 3000,
                fp = "smoke-fp"
            )
        )
        val activity = launch()
        activity.findViewById<TextView>(R.id.tabLog).performClick()
        assertEquals("33,000원", text(activity, R.id.tvLogNet))
        assertEquals("1건", text(activity, R.id.tvLogCount))
        assertTrue(text(activity, R.id.tvLogFare).contains("30,000원"))
    }
}
