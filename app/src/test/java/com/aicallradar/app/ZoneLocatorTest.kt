package com.aicallradar.app

import android.Manifest
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import com.aicallradar.app.data.ZoneLocator
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 마지막 좌표만 읽던 문제 — 권한·캐시·능동 갱신이 모두 최신 좌표로 이어지는지 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ZoneLocatorTest {

    private val app: Application get() = RuntimeEnvironment.getApplication()

    private fun locationManager(): LocationManager =
        app.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private fun fix(provider: String, lat: Double, lon: Double, at: Long = System.currentTimeMillis()): Location =
        Location(provider).apply {
            latitude = lat
            longitude = lon
            time = at
            accuracy = 5f
        }

    @Before
    fun setUp() {
        ZoneLocator.resetForTest()
        shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        shadowOf(locationManager()).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        shadowOf(locationManager()).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
    }

    @After
    fun tearDown() {
        ZoneLocator.resetForTest()
    }

    @Test
    fun cachedFixBecomesMyZone() {
        shadowOf(locationManager()).setLastKnownLocation(
            LocationManager.GPS_PROVIDER,
            fix(LocationManager.GPS_PROVIDER, 37.5040, 127.0489)
        )

        val loc = ZoneLocator.lastLocation(app)
        assertNotNull(loc)
        assertEquals(37.5040, loc!!.first, 1e-6)
        assertEquals("seolleung_s", ZoneLocator.currentZone(app)?.id)
    }

    @Test
    fun activeUpdateIsUsedEvenWhenCacheIsEmpty() {
        shadowOf(locationManager()).setLastKnownLocation(LocationManager.GPS_PROVIDER, null)

        // 캐시가 비어 있으면 예전 코드로는 영영 null 이었다.
        assertNull(ZoneLocator.lastLocation(app))

        ZoneLocator.startVisible(app)
        shadowOf(locationManager()).simulateLocation(
            LocationManager.GPS_PROVIDER,
            fix(LocationManager.GPS_PROVIDER, 37.5059, 127.0552, System.currentTimeMillis())
        )
        shadowOf(Looper.getMainLooper()).idle()

        val loc = ZoneLocator.lastLocation(app)
        assertNotNull(loc)
        assertEquals("posco", ZoneLocator.currentZone(app)?.id)
    }

    @Test
    fun newFixNotifiesWatchersSoScreenRedraws() {
        var hits = 0
        ZoneLocator.addWatcher { hits++ }
        ZoneLocator.startVisible(app)
        shadowOf(locationManager()).simulateLocation(
            LocationManager.GPS_PROVIDER,
            fix(LocationManager.GPS_PROVIDER, 37.5006, 127.0364)
        )
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, hits)
    }

    @Test
    fun freshFixIsPreferredOverOlderCache() {
        shadowOf(locationManager()).setLastKnownLocation(
            LocationManager.NETWORK_PROVIDER,
            fix(LocationManager.NETWORK_PROVIDER, 37.5040, 127.0489, System.currentTimeMillis() - 3_600_000L)
        )
        ZoneLocator.startVisible(app)
        shadowOf(locationManager()).simulateLocation(
            LocationManager.GPS_PROVIDER,
            fix(LocationManager.GPS_PROVIDER, 37.4963, 127.0527)
        )
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("hanti", ZoneLocator.currentZone(app)?.id)
        assertEquals(37.4963, ZoneLocator.lastLocation(app)!!.first, 1e-6)
    }

    @Test
    fun farFromGangnamHasNoZoneButStillHasCoordinates() {
        ZoneLocator.startVisible(app)
        shadowOf(locationManager()).simulateLocation(
            LocationManager.GPS_PROVIDER,
            fix(LocationManager.GPS_PROVIDER, 35.1796, 129.0756) // 부산
        )
        shadowOf(Looper.getMainLooper()).idle()

        assertNull(ZoneLocator.currentZone(app))
        assertNotNull(ZoneLocator.lastLocation(app))
    }

    @Test
    fun withoutPermissionNothingIsReturned() {
        shadowOf(app).denyPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        shadowOf(locationManager()).setLastKnownLocation(
            LocationManager.GPS_PROVIDER,
            fix(LocationManager.GPS_PROVIDER, 37.5040, 127.0489)
        )
        assertNull(ZoneLocator.lastLocation(app))
        assertNull(ZoneLocator.currentZone(app))
    }

    @Test
    fun locationServiceOffIsReported() {
        shadowOf(locationManager()).setLocationEnabled(false)
        assertFalse(ZoneLocator.isLocationEnabled(app))

        shadowOf(locationManager()).setLocationEnabled(true)
        assertTrue(ZoneLocator.isLocationEnabled(app))
    }
}
