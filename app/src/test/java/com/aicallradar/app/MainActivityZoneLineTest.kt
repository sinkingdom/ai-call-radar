package com.aicallradar.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.widget.TextView
import com.aicallradar.app.data.DongGeocoder
import com.aicallradar.app.data.DrivingLogRepository
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.ZoneLocator
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 강남 밖(천호동)에 있을 때 상단 위치 줄이 "강남 스팟 밖 · 삼성역·무역센터 6.5km" 대신
 * 동네 이름(없으면 '내 주변')과 탐색 반경을 보여 주는지 확인한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivityZoneLineTest {

    private val app get() = RuntimeEnvironment.getApplication()

    private fun locationManager(): LocationManager =
        app.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private fun text(activity: Activity, id: Int): String =
        (activity.findViewById<TextView>(id).text ?: "").toString()

    @Before
    fun setUp() {
        ZoneLocator.resetForTest()
        DongGeocoder.resetForTest()
        app.getSharedPreferences("aicall_trial", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("aicall_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        DrivingLogRepository.resetForTest(app)
        shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        shadowOf(locationManager()).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        shadowOf(locationManager()).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        // 천호역 인근 — 강남 7개 스팟에서 10km 넘게 떨어진 곳.
        shadowOf(locationManager()).setLastKnownLocation(
            LocationManager.GPS_PROVIDER,
            Location(LocationManager.GPS_PROVIDER).apply {
                latitude = 37.5385
                longitude = 127.1242
                time = System.currentTimeMillis()
                accuracy = 8f
            }
        )
    }

    @After
    fun tearDown() {
        ZoneLocator.resetForTest()
        DongGeocoder.resetForTest()
    }

    private fun launch(): Activity =
        Robolectric.buildActivity(MainActivity::class.java).setup().get()

    @Test
    fun outsideGangnamNeverShowsSpotNameOrDistance() {
        val name = text(launch(), R.id.tvZoneName)
        assertFalse(name, name.contains("강남"))
        assertFalse(name, name.contains("삼성역"))
        assertFalse(name, name.contains("무역센터"))
        assertFalse(name, name.contains("km"))
    }

    @Test
    fun outsideGangnamShowsNeighbourhoodAndRadius() {
        val name = text(launch(), R.id.tvZoneName)
        assertTrue(name, name.endsWith("· 반경 500m"))
        val head = name.substringBefore(" · 반경")
        assertTrue(head, head == "내 주변" || head.endsWith("동") || head.endsWith("구"))
    }

    @Test
    fun secondLineKeepsFifteenMinuteCount() {
        val desc = text(launch(), R.id.tvZoneDesc)
        assertTrue(desc, desc.contains("15분"))
        assertTrue(desc, desc.contains("건"))
    }

    @Test
    fun oneKilometreSettingShowsInZoneLine() {
        Prefs.setDistLimitMeters(app, 1000)
        val name = text(launch(), R.id.tvZoneName)
        assertTrue(name, name.endsWith("· 반경 1km"))
    }
}
