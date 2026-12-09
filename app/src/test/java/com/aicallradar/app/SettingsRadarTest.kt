package com.aicallradar.app

import android.app.Activity
import android.content.Context
import android.widget.Switch
import android.widget.TextView
import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.Prefs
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

/** ⚙️ 설정 화면의 탐색 반경 칩·감시 앱 스위치가 저장값과 화면에 함께 반영되는지 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsRadarTest {

    private val ctx: Context
        get() = RuntimeEnvironment.getApplication()

    @Before
    fun reset() {
        ctx.getSharedPreferences("aicall_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun launch(): Activity =
        Robolectric.buildActivity(SettingsActivity::class.java).setup().get()

    private fun switch(activity: Activity, id: Int): Switch = activity.findViewById(id)

    private fun chip(activity: Activity, id: Int): TextView = activity.findViewById(id)

    // ------------------------------------------------------------ 화면 구성

    @Test
    fun settingsScreenHasRadiusAndAppControls() {
        val settings = launch()
        assertNotNull(chip(settings, R.id.chipRadius500))
        assertNotNull(chip(settings, R.id.chipRadius1000))
        for (id in listOf(R.id.swAppKakao, R.id.swAppTmap, R.id.swAppLogi, R.id.swAppColma)) {
            assertNotNull(switch(settings, id))
        }
    }

    @Test
    fun callGradeCheckboxesAreNotBroughtBack() {
        val settings = launch()
        for (id in listOf("swTypeNormal", "swTypeRec", "swTypeVip", "swKakaoTypes", "chipNormal")) {
            assertEquals(0, settings.resources.getIdentifier(id, "id", settings.packageName))
        }
    }

    // ------------------------------------------------------------ 탐색 반경

    @Test
    fun radiusChipsShowTheSavedValue() {
        val settings = launch()
        assertEquals("500m", chip(settings, R.id.chipRadius500).text.toString())
        assertEquals("1km", chip(settings, R.id.chipRadius1000).text.toString())
    }

    @Test
    fun tapping1kmSavesTheRadius() {
        val settings = launch()
        chip(settings, R.id.chipRadius1000).performClick()
        assertEquals(1000, Prefs.distLimitMeters(ctx))
    }

    @Test
    fun tapping500mGoesBackToTheDefault() {
        Prefs.setDistLimitMeters(ctx, 1000)
        val settings = launch()
        chip(settings, R.id.chipRadius500).performClick()
        assertEquals(500, Prefs.distLimitMeters(ctx))
    }

    // ------------------------------------------------------------ 감시 앱

    @Test
    fun appSwitchesStartOnForAllFourApps() {
        val settings = launch()
        for (id in listOf(R.id.swAppKakao, R.id.swAppTmap, R.id.swAppLogi, R.id.swAppColma)) {
            assertTrue(switch(settings, id).isChecked)
        }
    }

    @Test
    fun turningAnAppOffIsSaved() {
        val settings = launch()
        switch(settings, R.id.swAppTmap).performClick()
        assertFalse(Prefs.isAppEnabled(ctx, CallApp.TMAP.id))
        assertFalse(switch(settings, R.id.swAppTmap).isChecked)
    }

    @Test
    fun turningAnAppBackOnIsSaved() {
        Prefs.setAppEnabled(ctx, CallApp.LOGI.id, false)
        val settings = launch()
        assertFalse(switch(settings, R.id.swAppLogi).isChecked)
        switch(settings, R.id.swAppLogi).performClick()
        assertTrue(Prefs.isAppEnabled(ctx, CallApp.LOGI.id))
    }

    @Test
    fun theLastWatchedAppCannotBeSwitchedOff() {
        Prefs.setEnabledApps(ctx, setOf(CallApp.KAKAO.id))
        val settings = launch()
        switch(settings, R.id.swAppKakao).performClick()
        assertTrue(Prefs.isAppEnabled(ctx, CallApp.KAKAO.id))
        assertTrue(switch(settings, R.id.swAppKakao).isChecked)
    }
}
