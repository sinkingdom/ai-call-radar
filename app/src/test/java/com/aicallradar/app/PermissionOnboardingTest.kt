package com.aicallradar.app

import android.Manifest
import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 시작 전 권한 안내의 순서·문구·진행 판정 — 화면이 그대로 그리는 값들. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PermissionOnboardingTest {

    private val none: Map<PermissionOnboarding.Key, Boolean> =
        PermissionOnboarding.Key.values().associateWith { false }

    private fun only(vararg on: PermissionOnboarding.Key): Map<PermissionOnboarding.Key, Boolean> =
        PermissionOnboarding.Key.values().associateWith { it in on }

    @Test
    fun stepsFollowTheOrderTheDriverMeetsThem() {
        assertEquals(
            listOf(
                PermissionOnboarding.Key.LOCATION,
                PermissionOnboarding.Key.NOTIFICATION,
                PermissionOnboarding.Key.ACCESSIBILITY,
                PermissionOnboarding.Key.OVERLAY
            ),
            PermissionOnboarding.steps.map { it.key }
        )
        assertEquals(listOf(1, 2, 3, 4), PermissionOnboarding.steps.map { it.number })
        assertEquals(
            listOf("위치 권한", "알림 권한", "접근성 (콜 정보 읽기)", "다른 앱 위에 표시"),
            PermissionOnboarding.steps.map { it.title }
        )
    }

    @Test
    fun everyStepSaysWhereToTapAndWhatToPress() {
        assertEquals(
            listOf("위치 허용하기", "알림 허용하기", "접근성 켜기", "다른 앱 위에 표시 켜기"),
            PermissionOnboarding.steps.map { it.button }
        )
        for (step in PermissionOnboarding.steps) {
            assertTrue(step.title, step.reason.isNotBlank())
            assertTrue(step.title, step.howTo.isNotEmpty())
            assertTrue(step.title, step.howTo.all { it.isNotBlank() })
        }
        val location = PermissionOnboarding.steps[0]
        assertTrue(location.howTo.first().contains("앱 사용 중에만 허용"))
        val notification = PermissionOnboarding.steps[1]
        assertTrue(notification.howTo.first().contains("허용"))
        val accessibility = PermissionOnboarding.steps[2]
        assertTrue(accessibility.howTo.first().contains("설치된 앱"))
        assertTrue(accessibility.howTo.first().contains("사용 중"))
        val overlay = PermissionOnboarding.steps[3]
        assertTrue(overlay.howTo.first().contains("허용"))
    }

    /** Play 심사(AccessibilityService 고지) — 읽기만 하고 누르지 않는다는 문구가 반드시 남는다. */
    @Test
    fun accessibilityStepSaysItOnlyReadsAndNeverTaps() {
        val accessibility = PermissionOnboarding.steps[2]
        val text = accessibility.reason + " " + (accessibility.note ?: "")
        assertTrue(text, text.contains("자동 수락"))
        assertTrue(text, accessibility.note!!.contains("제한된 설정 허용"))
        assertTrue(text, accessibility.note!!.contains("화면의 콜 정보만"))
    }

    @Test
    fun statusLabelsAreCheckOrNeed() {
        assertEquals("✅ 허용됨", PermissionOnboarding.statusLabel(true))
        assertEquals("⚪ 필요", PermissionOnboarding.statusLabel(false))
    }

    @Test
    fun currentIsTheFirstMissingStepInOrder() {
        assertEquals(PermissionOnboarding.Key.LOCATION, PermissionOnboarding.current(none)!!.key)

        // 위치를 켜고 나면 다음은 알림 — 접근성이 아니라 순서대로 이어진다.
        assertEquals(
            PermissionOnboarding.Key.NOTIFICATION,
            PermissionOnboarding.current(only(PermissionOnboarding.Key.LOCATION))!!.key
        )
        assertEquals(
            PermissionOnboarding.Key.ACCESSIBILITY,
            PermissionOnboarding.current(
                only(PermissionOnboarding.Key.LOCATION, PermissionOnboarding.Key.NOTIFICATION)
            )!!.key
        )
        assertEquals(
            PermissionOnboarding.Key.OVERLAY,
            PermissionOnboarding.current(
                only(
                    PermissionOnboarding.Key.LOCATION,
                    PermissionOnboarding.Key.NOTIFICATION,
                    PermissionOnboarding.Key.ACCESSIBILITY
                )
            )!!.key
        )
    }

    @Test
    fun currentIsNullOnlyWhenAllFourAreOn() {
        val all = PermissionOnboarding.Key.values().associateWith { true }
        assertNull(PermissionOnboarding.current(all))
        assertTrue(PermissionOnboarding.allGranted(all))
        assertFalse(PermissionOnboarding.allGranted(only(PermissionOnboarding.Key.LOCATION)))
    }

    @Test
    fun progressCountsTheOnesAlreadyGranted() {
        assertEquals("0/4", PermissionOnboarding.progressLabel(none))
        assertEquals(
            "2/4",
            PermissionOnboarding.progressLabel(
                only(PermissionOnboarding.Key.LOCATION, PermissionOnboarding.Key.ACCESSIBILITY)
            )
        )
        assertEquals(
            "4/4",
            PermissionOnboarding.progressLabel(PermissionOnboarding.Key.values().associateWith { true })
        )
    }

    @Test
    fun lockTitleAndFooterTalkAboutTheRadarAndTheRestOfTheApp() {
        assertTrue(PermissionOnboarding.RADAR_LOCK_TITLE.contains("500m 레이더"))
        assertTrue(PermissionOnboarding.LOCK_FOOTER.contains("운행일지"))
        assertTrue(PermissionOnboarding.LOCK_FOOTER.contains("설정"))
        assertEquals("콜레이더 시작 전 권한 허용", PermissionOnboarding.DIALOG_TITLE)
        assertEquals("나중에", PermissionOnboarding.LATER)
    }

    /** 폰 상태 읽기 — 위치만 허용하면 위치만 ✅ 로 온다. */
    @Test
    fun grantedMapFollowsThePhonePermissions() {
        val ctx = RuntimeEnvironment.getApplication() as Application
        shadowOf(ctx).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val granted = PermissionOnboarding.granted(ctx)
        assertTrue(granted[PermissionOnboarding.Key.LOCATION]!!)
        assertFalse(granted[PermissionOnboarding.Key.ACCESSIBILITY]!!)
        assertFalse(granted[PermissionOnboarding.Key.OVERLAY]!!)
        assertFalse(PermissionOnboarding.allGranted(granted))
    }
}
