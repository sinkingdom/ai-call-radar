package com.aicallradar.app

import android.app.NotificationManager
import android.content.Context
import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.CallRecord
import com.aicallradar.app.data.NearbyCall
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.ReturnGuide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 상단 콜 알림 ON/OFF (v1.0.20).
 *
 * 사용자 요청: "콜이 몰리는 시간에 상단 알림이 화면 위로 떨어져 콜 잡는 데 방해가 된다."
 * 끄면 팝업만 멈추고, 수신 콜 수집·레이더·운행일지·복귀 교통편 알림은 그대로 돌아야 한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CallAlertToggleTest {

    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    private fun notificationCount(): Int {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return shadowOf(nm).size()
    }

    private fun clearNotifications() {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancelAll()
    }

    private fun record() = CallRecord(
        id = "1-abc",
        receivedAt = 1_796_000_000_000L,
        eventAt = 1_796_000_000_000L,
        pkg = "com.kakao.wheel.driver",
        app = CallApp.KAKAO.id,
        type = "normal",
        origin = "역삼동",
        destination = "잠실동",
        fare = 20000,
        isCash = false,
        netFare = 20000,
        badges = emptyList(),
        fp = "abc",
        zoneId = "unknown",
        raw = ""
    )

    private fun nearby() = NearbyCall(
        fp = "nb-1",
        distanceM = 320,
        callType = "일반",
        type = "normal",
        app = CallApp.KAKAO.id,
        origin = "역삼동",
        destination = "잠실동",
        fare = 20000,
        paymentType = "P",
        spot = "unknown",
        ts = 1_796_000_000_000L,
        eventType = "seen"
    )

    @Before
    fun reset() {
        ctx.getSharedPreferences("aicall_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        clearNotifications()
    }

    @Test
    fun callAlertsAreOnByDefault() {
        assertTrue(Prefs.callAlertsEnabled(ctx))
    }

    @Test
    fun switchIsRemembered() {
        Prefs.setCallAlertsEnabled(ctx, false)
        assertFalse(Prefs.callAlertsEnabled(ctx))
        Prefs.setCallAlertsEnabled(ctx, true)
        assertTrue(Prefs.callAlertsEnabled(ctx))
    }

    @Test
    fun offStopsTheCapturedCallPopup() {
        Prefs.setCallAlertsEnabled(ctx, false)
        Notifier.showCaptured(ctx, record())
        assertEquals(0, notificationCount())
    }

    @Test
    fun onShowsTheCapturedCallPopup() {
        Notifier.showCaptured(ctx, record())
        assertEquals(1, notificationCount())
    }

    @Test
    fun offStopsTheNearbyCallPopup() {
        Prefs.setCallAlertsEnabled(ctx, false)
        Notifier.showNearby(ctx, nearby())
        assertEquals(0, notificationCount())
    }

    @Test
    fun onShowsTheNearbyCallPopup() {
        Notifier.showNearby(ctx, nearby())
        assertEquals(1, notificationCount())
    }

    /** 끄는 것은 상단 콜 팝업뿐 — 운행을 마친 뒤 오는 복귀 교통편 알림은 그대로 와야 한다. */
    @Test
    fun offKeepsTheReturnGuideNotification() {
        Prefs.setCallAlertsEnabled(ctx, false)
        val result = ReturnGuide.Result(
            lat = 37.5,
            lng = 127.0,
            nearest = emptyList(),
            nearestDistM = 0,
            targets = emptyList(),
            stops = emptyList(),
            stations = emptyList()
        )
        Notifier.showReturn(ctx, result, System.currentTimeMillis())
        assertEquals(1, notificationCount())
    }

    /** 알림을 끄면 화면을 덮고 있던 팝업도 즉시 내려야 한다. */
    @Test
    fun turningOffClearsAlertsAlreadyOnScreen() {
        Notifier.showCaptured(ctx, record())
        Notifier.showNearby(ctx, nearby())
        assertEquals(2, notificationCount())
        Prefs.setCallAlertsEnabled(ctx, false)
        Notifier.clearCallAlerts(ctx)
        assertEquals(0, notificationCount())
    }
}
