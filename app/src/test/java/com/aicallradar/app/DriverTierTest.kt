package com.aicallradar.app

import android.app.Activity
import android.content.Context
import android.widget.Switch
import com.aicallradar.app.data.DashboardUrl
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

/**
 * 기사 등급 — 카카오T **프로 기사**(프리미엄 포함) / 로지·콜마너 **법인 기사**(법인 포함), v1.0.21.
 *
 * 일반 기사(기본)는 받을 수 없는 콜을 빼고 순번을 세므로, 이 값이 저장·설정 화면·웹 주소 세 곳에
 * 같이 실려야 한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DriverTierTest {

    private val ctx: Context
        get() = RuntimeEnvironment.getApplication()

    @Before
    fun reset() {
        ctx.getSharedPreferences("aicall_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun launch(): Activity =
        Robolectric.buildActivity(SettingsActivity::class.java).setup().get()

    // ------------------------------------------------------------------ Prefs

    @Test
    fun defaultsToNormalDriver() {
        assertFalse("기본은 일반 기사 — 프리미엄 콜 제외", Prefs.driverPro(ctx))
        assertFalse("기본은 일반 기사 — 법인 콜 제외", Prefs.driverCorp(ctx))
    }

    @Test
    fun proAndCorpAreSavedSeparately() {
        Prefs.setDriverPro(ctx, true)
        assertTrue(Prefs.driverPro(ctx))
        assertFalse(Prefs.driverCorp(ctx))

        Prefs.setDriverCorp(ctx, true)
        assertTrue(Prefs.driverPro(ctx))
        assertTrue(Prefs.driverCorp(ctx))

        Prefs.setDriverPro(ctx, false)
        assertFalse(Prefs.driverPro(ctx))
        assertTrue(Prefs.driverCorp(ctx))
    }

    // ------------------------------------------------------------ 설정 화면

    @Test
    fun settingsScreenHasDriverTierSwitches() {
        val settings = launch()
        val pro = settings.findViewById<Switch>(R.id.swDriverPro)
        val corp = settings.findViewById<Switch>(R.id.swDriverCorp)
        assertNotNull(pro)
        assertNotNull(corp)
        assertFalse(pro.isChecked)
        assertFalse(corp.isChecked)
    }

    @Test
    fun savedTierShowsOnTheSettingsScreen() {
        Prefs.setDriverPro(ctx, true)
        val settings = launch()
        assertTrue(settings.findViewById<Switch>(R.id.swDriverPro).isChecked)
        assertFalse(settings.findViewById<Switch>(R.id.swDriverCorp).isChecked)
    }

    @Test
    fun togglingSwitchSavesTheTier() {
        val settings = launch()
        settings.findViewById<Switch>(R.id.swDriverPro).isChecked = true
        assertTrue(Prefs.driverPro(ctx))
        settings.findViewById<Switch>(R.id.swDriverCorp).isChecked = true
        assertTrue(Prefs.driverCorp(ctx))
        settings.findViewById<Switch>(R.id.swDriverPro).isChecked = false
        assertFalse(Prefs.driverPro(ctx))
        assertTrue(Prefs.driverCorp(ctx))
    }

    // --------------------------------------------------------- 웹 주소(등급)

    @Test
    fun dashboardUrlCarriesOnlyTheTiersThatAreOn() {
        val base = "http://175.45.201.150:8082"
        assertEquals(
            "http://175.45.201.150:8082/?lat=37.500000&lng=127.000000",
            DashboardUrl.build(base, 37.5, 127.0)
        )
        assertEquals(
            "http://175.45.201.150:8082/?lat=37.500000&lng=127.000000&pro=1",
            DashboardUrl.build(base, 37.5, 127.0, 0, proDriver = true)
        )
        assertEquals(
            "http://175.45.201.150:8082/?lat=37.500000&lng=127.000000&corp=1",
            DashboardUrl.build(base, 37.5, 127.0, 0, corpDriver = true)
        )
        assertEquals(
            "http://175.45.201.150:8082/?lat=37.500000&lng=127.000000&radius=500&pro=1&corp=1",
            DashboardUrl.build(base, 37.5, 127.0, 500, proDriver = true, corpDriver = true)
        )
    }

    @Test
    fun tierIsPassedEvenWithoutAFix() {
        assertEquals(
            "http://h:1/",
            DashboardUrl.build("http://h:1", null, null)
        )
        assertEquals(
            "http://h:1/?pro=1",
            DashboardUrl.build("http://h:1", null, null, 0, proDriver = true)
        )
        assertEquals(
            "http://h:1/?pro=1&corp=1",
            DashboardUrl.build("http://h:1", null, null, 0, proDriver = true, corpDriver = true)
        )
    }
}
