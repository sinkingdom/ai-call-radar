package com.aicallradar.app

import android.content.Context
import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.CallType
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

    // ------------------------------------------------------- 플로팅 바 동네

    @Test
    fun lastDongIsKeptForTheFloatingBar() {
        assertEquals(null, Prefs.lastDong(ctx))
        Prefs.setLastDong(ctx, "  역삼동 ")
        assertEquals("역삼동", Prefs.lastDong(ctx))
        Prefs.setLastDong(ctx, "")
        assertEquals(null, Prefs.lastDong(ctx))
    }

    // ------------------------------------------------------------ 받을 콜 등급

    /**
     * v1.0.19 — 제휴(070)는 기본으로 받지 않는다(2026-12-10 사용자 지시 "제휴콜은 안 들어오게 해줘").
     * 나머지 다섯 등급은 그대로 기본 허용이다.
     */
    @Test
    fun partnerIsOffByDefaultAndTheOtherFiveGradesAreOn() {
        assertEquals(
            setOf("low", "normal", "rec", "vip", "home"),
            Prefs.kakaoTypes(ctx)
        )
        assertFalse(Prefs.wantsCallType(ctx, CallType.PARTNER.id))
        for (id in CallType.KAKAO_GRADES - CallType.PARTNER.id) {
            assertTrue("$id", Prefs.wantsCallType(ctx, id))
        }
    }

    @Test
    fun defaultKakaoTypesAreEveryGradeExceptPartner() {
        assertEquals(CallType.KAKAO_GRADES - CallType.PARTNER.id, Prefs.DEFAULT_KAKAO_TYPES)
        assertFalse(Prefs.DEFAULT_KAKAO_TYPES.contains("partner"))
    }

    /** v1.0.8~v1.0.18 이 여섯 등급을 저장해 둔 기기 — 업데이트 직후 한 번만 제휴를 걷어 낸다. */
    @Test
    fun upgradeFromAnOlderInstallRemovesPartnerOnce() {
        ctx.getSharedPreferences("aicall_prefs", Context.MODE_PRIVATE)
            .edit()
            .putStringSet("kakao_types", setOf("partner", "low", "normal", "rec", "vip", "home"))
            .commit()

        assertEquals(
            setOf("low", "normal", "rec", "vip", "home"),
            Prefs.kakaoTypes(ctx)
        )
        assertFalse(Prefs.wantsCallType(ctx, "partner"))
        // 저장소에도 이미 반영되어 있다(다시 켜도 돌아오지 않음).
        assertEquals(
            setOf("low", "normal", "rec", "vip", "home"),
            ctx.getSharedPreferences("aicall_prefs", Context.MODE_PRIVATE).getStringSet("kakao_types", null)
        )
    }

    /** 이전은 한 번짜리다 — 그 뒤에 제휴를 다시 고르면 그대로 유지된다. */
    @Test
    fun partnerCanBeTurnedBackOnAfterTheOneTimeMigration() {
        ctx.getSharedPreferences("aicall_prefs", Context.MODE_PRIVATE)
            .edit()
            .putStringSet("kakao_types", setOf("partner", "normal"))
            .commit()
        assertFalse(Prefs.wantsCallType(ctx, "partner"))

        Prefs.setKakaoTypes(ctx, setOf("partner", "normal", "rec"))
        assertTrue(Prefs.wantsCallType(ctx, "partner"))
        assertEquals(setOf("partner", "normal", "rec"), Prefs.kakaoTypes(ctx))
    }

    /** 기본값이 넓어져도 설정에서 끈 등급은 그대로 존중한다(저장값이 있으면 그것을 쓴다). */
    @Test
    fun savedKakaoGradeChoiceStillFilters() {
        Prefs.setKakaoTypes(ctx, setOf("normal", "rec", "vip"))
        assertFalse(Prefs.wantsCallType(ctx, "partner"))
        assertFalse(Prefs.wantsCallType(ctx, "low"))
        assertFalse(Prefs.wantsCallType(ctx, "home"))
        assertTrue(Prefs.wantsCallType(ctx, "rec"))
    }

    // ------------------------------------------------------ 시작 전 권한 안내

    /**
     * 기본 감시 패키지에 카카오 T 대리 실제 패키지가 들어 있어야 한다 —
     * v1.0.13 까지 `com.kakao.taxi.driver` 만 있어 대리 콜·운행일지가 0건으로 남았다(2026-12-10 실기기 확인).
     * 카카오 T 픽커(`com.kakaomobility.flexer`)는 퀵·배송 콜이 섞여 기본값에 넣지 않는다.
     * v1.0.34 부터 `com.kakao.taxi.driver` 는 기본값에서 뺐다 — 플레이 스토어에서 확인한 그 패키지는
     * **카카오 T 택시 기사용**이라 택시 콜이 대리 콜로 들어온다(접근성 잠금 목록에서도 제외).
     */
    @Test
    fun defaultPackagesCoverKakaoWheelDriverOnly() {
        val defaults = Prefs.packages(ctx)
        assertTrue(defaults.contains("com.kakao.wheel.driver"))
        assertFalse(defaults.contains("com.kakao.taxi.driver"))
        assertTrue(defaults.contains("com.logisoft.SmartDual1"))
        assertFalse(defaults.contains("com.kakaomobility.flexer"))
        assertEquals(CallApp.KAKAO, CallApp.ofPackage("com.kakao.wheel.driver"))
    }

    /** '나중에'를 누르면 잠시만 조용해지고, 유예 시간이 지나면 다시 묻는다. */
    @Test
    fun laterSnoozesThePermissionDialogOnlyForAWhile() {
        val t0 = 1_000_000L
        assertFalse(Prefs.permissionDialogSnoozed(ctx, t0))

        Prefs.snoozePermissionDialog(ctx, t0)
        assertTrue(Prefs.permissionDialogSnoozed(ctx, t0))
        assertTrue(Prefs.permissionDialogSnoozed(ctx, t0 + Prefs.PERM_SNOOZE_MS - 1))
        assertFalse(Prefs.permissionDialogSnoozed(ctx, t0 + Prefs.PERM_SNOOZE_MS + 1))

        Prefs.clearPermissionDialogSnooze(ctx)
        assertFalse(Prefs.permissionDialogSnoozed(ctx, t0))
    }
}
