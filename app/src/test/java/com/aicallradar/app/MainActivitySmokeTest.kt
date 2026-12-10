package com.aicallradar.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlertDialog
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
            .putString("vip_code", "FRIEND-CODE")
            .putString("vip_verified", "server")
            .putString("vip_device", "aid-test")
            .commit()
        val activity = launch()
        assertEquals("PRO (지인 무료)", text(activity, R.id.tvTier))
        val settings = launchSettings()
        assertTrue(text(settings, R.id.tvTierDesc).contains("FRIEND-CODE"))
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
        // 상단 '오늘 순수익' 요약 바는 웹의 첫 통합 카드로 일원화하며 없앴다(운행일지 탭에 그대로 있다).
        assertEquals(0, activity.resources.getIdentifier("tvTodayNet", "id", activity.packageName))
    }

    @Test
    fun settingsScreenKeepsOnlyTheThingsADriverTurnsOn() {
        val settings = launchSettings()
        // 필수 권한 4종 · PRO 코드만 남는다 — 플로팅 바 스위치는 첫 화면 버튼과 겹쳐 없앴다(v1.0.11).
        assertNotNull(settings.findViewById<View>(R.id.btnA11y))
        assertNotNull(settings.findViewById<View>(R.id.btnLoc))
        assertNotNull(settings.findViewById<View>(R.id.btnOverlay))
        assertNotNull(settings.findViewById<View>(R.id.btnNoti))
        assertNotNull(settings.findViewById<View>(R.id.btnVip))
        assertEquals(0, settings.resources.getIdentifier("swFloat", "id", settings.packageName))
    }

    /** v1.0.11 — 첫 화면 웹의 '플로팅 바' 버튼을 진짜 화면 위 바에 잇는 스크립트가 걸려 있는지. */
    @Test
    fun firstScreenFloatButtonIsWiredToTheOverlay() {
        assertTrue(FloatingBarToggle.WIRE_JS.contains("setFloatingBar"))
        assertTrue(FloatingBarToggle.WIRE_JS.contains(FloatingBarToggle.NAME))
        assertTrue(FloatingBarToggle.WIRE_JS.contains("toggleFloatBar"))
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
        assertEquals("📡 레이더", text(activity, R.id.tabRadar))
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
        assertTrue(text(activity, R.id.tvLogShift).contains("08:00 ~"))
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

    // --------------------------------------------------- 시작 전 권한 안내

    /** 첫 실행·미허용 상태 — 레이더 본문은 권한 온보딩 가람막으로 덮여 있다. */
    @Test
    fun radarIsCoveredByThePermissionOnboardingUntilAllFourAreOn() {
        val activity = launch()
        val lock = activity.findViewById<View>(R.id.radarLock)
        assertNotNull(lock)
        assertEquals(View.VISIBLE, lock.visibility)
        assertTrue(containsText(lock, "위치·알림·접근성 권한을 켜야 500m 레이더가 작동합니다"))
        assertTrue(containsText(lock, "1단계 · 위치 권한"))
        assertTrue(containsText(lock, "3단계 · 접근성 (콜 정보 읽기)"))
        assertTrue(containsText(lock, "자동 수락"))
        assertTrue(containsText(lock, "접근성 켜기"))
    }

    /** 잠겨 있어도 앱 전체가 먹통은 아니다 — 설정·운행일지 탭은 그대로 쓸 수 있다. */
    @Test
    fun logbookTabStaysUsableWhileTheRadarIsLocked() {
        val activity = launch()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.radarLock).visibility)
        activity.findViewById<TextView>(R.id.tabLog).performClick()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.pageLog).visibility)
        assertEquals("0원", text(activity, R.id.tvLogNet))
    }

    /** 상단 배너를 누르면 권한 안내 다이얼로그가 다시 뜨고, '나중에'는 유예로 저장된다. */
    @Test
    fun bannerReopensThePermissionDialogAndLaterSnoozesIt() {
        val activity = launch()
        activity.findViewById<View>(R.id.permBanner).performClick()
        shadowOf(activity.mainLooper).idle()

        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull(dialog)
        assertTrue(dialog!!.isShowing)
        assertEquals("콜레이더 시작 전 권한 허용", shadowOf(dialog).title.toString())
        assertEquals("위치 허용하기", dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).text.toString())
        assertEquals("나중에", dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).text.toString())

        val ctx = RuntimeEnvironment.getApplication()
        assertFalse(com.aicallradar.app.data.Prefs.permissionDialogSnoozed(ctx))
        dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick()
        shadowOf(activity.mainLooper).idle()
        assertTrue(com.aicallradar.app.data.Prefs.permissionDialogSnoozed(ctx))
    }

    private fun containsText(root: View, needle: String): Boolean {
        if (root is TextView && root.text.contains(needle)) return true
        if (root is android.view.ViewGroup) {
            for (i in 0 until root.childCount) {
                if (containsText(root.getChildAt(i), needle)) return true
            }
        }
        return false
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
