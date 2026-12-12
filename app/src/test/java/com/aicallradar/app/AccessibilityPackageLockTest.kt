package com.aicallradar.app

import android.content.Context
import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/**
 * 접근성 서비스의 OS 차원 잠금(v1.0.34) 검사.
 *
 * `accessibility_service_config.xml` 의 `android:packageNames` 는 안드로이드가 접근성 이벤트를
 * 전달할 앱을 정한다. 여기서 한 패키지가 빠지면 그 앱의 콜이 **조용히** 안 잡히고, 반대로 다른 앱이
 * 들어가면 읽지 않아야 할 화면을 읽게 된다. 그래서 코드의 감시 목록([Prefs.DEFAULT_PACKAGES])과
 * 설정 파일의 잠금 목록이 글자 하나까지 같은지, 잠금 목록의 모든 이름이 대리 앱 4종으로 판정되는지
 * 테스트로 못 박는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AccessibilityPackageLockTest {

    private val ctx: Context
        get() = RuntimeEnvironment.getApplication()

    private val androidNs = "http://schemas.android.com/apk/res/android"

    /** 설정 XML 의 루트 태그와 속성을 이름으로 읽는다(컴파일된 XML 은 네임스페이스 표기가 흔들린다). */
    private fun configAttr(name: String): String? {
        val parser = ctx.resources.getXml(R.xml.accessibility_service_config)
        try {
            while (parser.eventType != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.START_TAG) {
                    for (i in 0 until parser.attributeCount) {
                        val local = parser.getAttributeName(i).substringAfter(':')
                        if (local == name) {
                            return parser.getAttributeValue(i) ?: parser.getAttributeValue(androidNs, name)
                        }
                    }
                    return null
                }
                parser.next()
            }
        } finally {
            parser.close()
        }
        return null
    }

    private fun lockedPackages(): List<String> =
        (configAttr("packageNames") ?: "")
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    @Test
    fun lockIsDeclared() {
        val raw = configAttr("packageNames")
        assertNotNull("accessibility_service_config.xml 에 android:packageNames 가 있어야 한다", raw)
        assertTrue("잠금 목록이 비어 있으면 OS 잠금이 걸리지 않는다", lockedPackages().isNotEmpty())
    }

    @Test
    fun lockMatchesWatchedPackagesExactly() {
        val watched = Prefs.DEFAULT_PACKAGES.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        assertEquals(
            "설정 파일의 잠금 목록과 Prefs.DEFAULT_PACKAGES 가 어긋나면 그 앱의 콜이 안 잡힌다",
            watched.toSet(),
            lockedPackages().toSet()
        )
    }

    @Test
    fun lockHasNoDuplicateOrMalformedEntry() {
        val locked = lockedPackages()
        assertEquals("같은 패키지가 두 번 들어 있다", locked.size, locked.toSet().size)
        locked.forEach { pkg ->
            assertEquals("패키지 이름에 앞뒤 공백이 있으면 그대로는 매칭되지 않는다", pkg.trim(), pkg)
            assertTrue("패키지 이름이 아니다: $pkg", Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$").matches(pkg))
        }
    }

    @Test
    fun everyLockedPackageIsOneOfTheFourCallApps() {
        val locked = lockedPackages()
        val apps = locked.map { CallApp.ofPackage(it) }
        assertFalse("잠금 목록에 대리 앱 4종으로 판정되지 않는 패키지가 있다: $locked", apps.contains(null))
        assertEquals(
            "카카오·티맵·로지·콜마너 네 앱이 모두 잠금 목록에 있어야 한다",
            setOf(CallApp.KAKAO, CallApp.TMAP, CallApp.LOGI, CallApp.COLMA),
            apps.filterNotNull().toSet()
        )
    }

    @Test
    fun lockCoversKnownVariantsOfEachCompany() {
        val locked = lockedPackages().toSet()
        // 플레이 스토어에서 확인한 기사용 앱 전부(2026-12-12).
        listOf(
            "com.kakao.wheel.driver",           // 카카오T 대리 기사용
            "com.tmapmobility.drive.driver",    // 티맵 대리 기사님
            "com.logisoft.Logi4",               // 로지D1
            "com.logisoft.Logi5",               // 로지D2
            "com.logisoft.SmartDual1",          // 로지분할
            "com.callmanerdriver2sharp1",       // 콜마너
            "com.callmanerdriver2sharp2",       // 콜마너2
            "com.callmanerdriver2sharp3",       // 콜마너3
            "com.callmanerdriver2sharp4"        // 콜마너4
        ).forEach { pkg ->
            assertTrue("잠금 목록에 $pkg 가 빠졌다", locked.contains(pkg))
        }
    }

    @Test
    fun lockKeepsForeignAppsOut() {
        val locked = lockedPackages().toSet()
        listOf(
            "com.kakao.taxi.driver",     // 카카오 T 택시 기사용 — 대리 콜이 아니다
            "com.kakaomobility.flexer",  // 카카오 T 픽커 — 퀵·배송 콜이 섞인다
            "com.skt.tmap.ku",           // 티맵 내비
            "com.kakao.navi",            // 카카오내비
            "com.nhn.android.nmap",      // 네이버 지도
            "com.locnall.KimGiSa",       // 김기사
            "com.aicallradar.app"        // 우리 앱
        ).forEach { pkg ->
            assertFalse("잠금 목록에 들어가면 안 되는 패키지: $pkg", locked.contains(pkg))
        }
    }

    @Test
    fun lockKeepsEventTypesTheParserNeeds() {
        // 컴파일된 리소스에서 accessibilityEventTypes 는 이름이 아니라 비트마스크 정수로 들어 있다.
        val raw = configAttr("accessibilityEventTypes") ?: ""
        val needed = mapOf(
            android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED to "typeWindowStateChanged",   // 콜 카드 화면
            android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED to "typeWindowContentChanged", // 화면 갱신
            android.view.accessibility.AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED to "typeViewTextChanged",           // 금액·목적지 글자 변화
            android.view.accessibility.AccessibilityEvent.TYPE_VIEW_CLICKED to "typeViewClicked"                      // 운행 시작·완료 버튼 클릭(v1.0.32)
        )
        val t = raw.trim()
        val mask = if (t.startsWith("0x", true)) t.substring(2).toIntOrNull(16) else t.toIntOrNull()
        if (mask != null) {
            needed.forEach { (bit, name) ->
                assertEquals("접근성 이벤트 종류 $name 가 빠졌다(mask=$mask)", bit, mask and bit)
            }
        } else {
            needed.values.forEach { name ->
                assertTrue("접근성 이벤트 종류 $name 가 빠졌다", raw.contains(name))
            }
        }
        assertTrue("화면 내용을 읽을 수 없으면 콜 카드를 파싱할 수 없다", (configAttr("canRetrieveWindowContent") ?: "").let { it == "true" || it == "1" })
    }
}
// TEMP-DEBUG
