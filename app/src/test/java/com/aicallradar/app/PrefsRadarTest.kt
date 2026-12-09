package com.aicallradar.app

import android.content.Context
import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** ⚙️ 설정의 탐색 반경·감시 앱 저장이 기대대로 동작하는지 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrefsRadarTest {

    private val ctx: Context
        get() = RuntimeEnvironment.getApplication()

    @Before
    fun reset() {
        ctx.getSharedPreferences("aicall_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    // ------------------------------------------------------------ 탐색 반경

    @Test
    fun radiusDefaultsTo500m() {
        assertEquals(500, Prefs.distLimitMeters(ctx))
        assertEquals("500m", Prefs.radiusLabel(ctx))
    }

    @Test
    fun radiusCanSwitchTo1km() {
        Prefs.setDistLimitMeters(ctx, 1000)
        assertEquals(1000, Prefs.distLimitMeters(ctx))
        assertEquals("1km", Prefs.radiusLabel(ctx))
    }

    @Test
    fun radiusRejectsValuesOtherThanTheTwoOptions() {
        Prefs.setDistLimitMeters(ctx, 750)
        assertEquals(500, Prefs.distLimitMeters(ctx))

        // 예전 판올림이 남긴 이상한 값도 기본 500m 로 돌아온다.
        ctx.getSharedPreferences("aicall_prefs", Context.MODE_PRIVATE)
            .edit().putString("dist_limit", "500m").commit()
        assertEquals(500, Prefs.distLimitMeters(ctx))
    }

    @Test
    fun radiusOptionsAre500And1000() {
        assertEquals(listOf(500, 1000), Prefs.RADII)
    }

    // ------------------------------------------------------------ 감시 앱

    @Test
    fun allFourAppsAreWatchedByDefault() {
        val apps = Prefs.enabledApps(ctx)
        assertEquals(4, apps.size)
        for (app in CallApp.values()) {
            assertTrue(app.id, Prefs.isAppEnabled(ctx, app.id))
        }
    }

    @Test
    fun appCanBeTurnedOffAndBackOn() {
        assertTrue(Prefs.setAppEnabled(ctx, CallApp.TMAP.id, false))
        assertFalse(Prefs.isAppEnabled(ctx, CallApp.TMAP.id))
        assertEquals(3, Prefs.enabledApps(ctx).size)

        assertTrue(Prefs.setAppEnabled(ctx, CallApp.TMAP.id, true))
        assertTrue(Prefs.isAppEnabled(ctx, CallApp.TMAP.id))
        assertEquals(4, Prefs.enabledApps(ctx).size)
    }

    @Test
    fun lastWatchedAppCannotBeTurnedOff() {
        Prefs.setEnabledApps(ctx, setOf(CallApp.KAKAO.id))
        assertFalse(Prefs.setAppEnabled(ctx, CallApp.KAKAO.id, false))
        assertTrue(Prefs.isAppEnabled(ctx, CallApp.KAKAO.id))
    }

    @Test
    fun appOrderFollowsTheDriverApps() {
        assertEquals(listOf("kakao", "tmap", "colma", "logi"), Prefs.enabledAppIds())
    }
}
