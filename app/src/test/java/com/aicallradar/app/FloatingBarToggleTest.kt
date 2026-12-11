package com.aicallradar.app

import android.app.Application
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings
import java.io.File

/**
 * 플로팅 바 두 개의 닫기 분리 (v1.0.27).
 *
 * 사용자 제보: "하나 끄니까 다 꺼지는데?"
 * 원인: v1.0.26까지 웹의 아래쪽 `#floatBar` 닫기 버튼이 `toggleFloatBar(false)` 를 불렀고,
 * 앱의 [FloatingBarToggle.WIRE_JS] 가 그 함수를 감싸 `setFloatingBar(false)` → `stopService` 로
 * 이어져 위쪽 화면 바(`FloatingBarService`)까지 함께 꺼졌다.
 *
 * 그래서 아래쪽 `닫기` 는 페이지의 `closeBottomFloatBar()` 만 부르도록 떼어 냈다. 이 파일은
 *  - [FloatingBarToggleTest]        : 저장소의 실제 `web/index.html` 과 [FloatingBarToggle.WIRE_JS] 를 JS 엔진으로 실행
 *  - [FloatingBarNativeContractTest]: 브리지 쪽 계약(`setFloatingBar` 만이 서비스를 멈춘다)을 Robolectric 으로 확인
 * 두 갈래로 나눠 검증한다.
 */
class FloatingBarToggleTest {

    private lateinit var engine: Js

    @Before
    fun setUp() {
        engine = Js()
        engine.eval(harness)
        // 페이지의 두 함수를 저장소에 있는 실제 코드 그대로 올린다.
        engine.eval("window.toggleFloatBar = function(force){" + functionBody(pageHtml(), "toggleFloatBar") + "};")
        engine.eval("window.closeBottomFloatBar = function(){" + functionBody(pageHtml(), "closeBottomFloatBar") + "};")
        // 아래쪽 바의 실제 `닫기` 버튼이 부르는 식(onclick) — 마크업까지 그대로 실행해 본다.
        engine.eval("window.__bottomCloseClick = function(){ " + bottomCloseOnclick() + " };")
    }

    /** 아래쪽 `#floatBar` 안 닫기 버튼의 onclick 식. */
    private fun bottomCloseOnclick(): String = Regex("class=\"float-close\"\\s+onclick=\"([^\"]+)\"")
        .find(pageHtml())?.groupValues?.get(1)
        ?: throw AssertionError("아래쪽 바의 닫기 버튼(onclick)을 찾지 못했습니다")

    private fun pageHtml(): String = repoFile("web/index.html").readText()

    /** 저장소 어디서 테스트를 돌려도 `web/index.html` 을 찾는다. */
    private fun repoFile(rel: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val f = File(dir, rel)
            if (f.isFile) return f
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $rel (user.dir=${System.getProperty("user.dir")})")
    }

    /** `function 이름(...) { ... }` 의 본문만 떼어 낸다(중괄호 짝 맞춤). */
    private fun functionBody(src: String, name: String): String {
        val head = Regex("function\\s+" + Regex.escape(name) + "\\s*\\([^)]*\\)\\s*\\{").find(src)
            ?: throw AssertionError("함수 $name 을(를) 찾지 못했습니다")
        var i = head.range.last
        var depth = 1
        while (i < src.length - 1) {
            i++
            when (src[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return src.substring(head.range.last + 1, i)
                }
            }
        }
        throw AssertionError("함수 $name 의 끝을 찾지 못했습니다")
    }

    /**
     * 페이지 환경을 JS 로 흉내 낸다.
     * `__serviceOn` 은 앱의 `FloatingBarService.isRunning` 자리 — `setFloatingBar(true/false)` 로만 바뀐다.
     */
    private val harness = """
var __w = this;
var __cls = {};
var __el = {
  classList: {
    contains: function(c){ return __cls[c] === true; },
    add: function(c){ __cls[c] = true; },
    remove: function(c){ delete __cls[c]; },
    toggle: function(c, on){
      var want = (arguments.length > 1) ? !!on : !(__cls[c] === true);
      if (want) { __cls[c] = true; } else { delete __cls[c]; }
      return want;
    }
  }
};
var document = { getElementById: function(id){ return (id === 'floatBar') ? __el : null; } };
var window = __w;
var __calls = [];
var __serviceOn = false;
var __allow = true;
window.AICallRadarNative = {
  setFloatingBar: function(on){
    __calls.push(!!on);
    if (!__allow) return false;
    __serviceOn = !!on;
    return true;
  },
  floatingBarOn: function(){ return __serviceOn; },
  callAlertsOn: function(){ return true; }
};
function __shown(){ return __cls['show'] === true; }
function __callsJson(){ return JSON.stringify(__calls); }
function __serviceOnNow(){ return !!__serviceOn; }
function __setService(on){ __serviceOn = !!on; }
function __setAllow(v){ __allow = !!v; }
"""

    private fun wire(): Any? = engine.eval(FloatingBarToggle.WIRE_JS)

    private fun shown(): Boolean = engine.eval("__shown()") as Boolean

    private fun calls(): String = engine.eval("__callsJson()") as String

    private fun serviceOn(): Boolean = engine.eval("__serviceOnNow()") as Boolean

    private fun js(expr: String): Any? = engine.eval(expr)

    // ---------------------------------------------------- 페이지 함수·배선

    /** 아래쪽 `닫기` 버튼은 아래쪽 전용 함수만 부른다 — 감싼 `toggleFloatBar` 를 타지 않는다. */
    @Test
    fun bottomCloseButtonCallsTheBottomOnlyFunction() {
        val html = pageHtml()
        assertTrue("아래쪽 바의 닫기 버튼이 closeBottomFloatBar() 를 불러야 합니다", html.contains("onclick=\"closeBottomFloatBar()\""))
        assertFalse("닫기 버튼이 toggleFloatBar(false) 를 부르면 위쪽 화면 바까지 꺼집니다", html.contains("toggleFloatBar(false)"))
        // 첫 화면 '플로팅 바' 버튼은 그대로 toggleFloatBar() 를 쓴다(위·아래 함께 토글).
        assertTrue(html.contains("onclick=\"toggleFloatBar()\""))
    }

    /** 아래쪽 닫기 함수 본문에는 네이티브·토글 호출이 없어야 한다(아래쪽만 닫는다). */
    @Test
    fun bottomCloseFunctionTouchesOnlyTheBottomBar() {
        val body = functionBody(pageHtml(), "closeBottomFloatBar")
        for (forbidden in listOf("setFloatingBar", "toggleFloatBar", "AICallRadarNative", "floatingBarOn")) {
            assertFalse("closeBottomFloatBar 안에서 $forbidden 을(를) 부르면 두 바가 다시 묶입니다", body.contains(forbidden))
        }
        assertTrue(body.contains("floatBar"))
        assertTrue(body.contains("remove('show')"))
    }

    /** 옛 페이지를 위한 WIRE_JS 의 대체 아래쪽 닫기도 서비스를 건드리지 않는다. */
    @Test
    fun wireFallbackBottomCloseDoesNotTouchTheService() {
        val src = FloatingBarToggle.WIRE_JS
        val idx = src.indexOf("window.closeBottomFloatBar = function")
        assertTrue("WIRE_JS 가 아래쪽 전용 닫기를 준비해 두어야 합니다", idx >= 0)
        val rest = src.substring(idx)
        val end = rest.indexOf("};")
        assertTrue(end > 0)
        val fallbackBody = rest.substring(0, end)
        assertFalse(fallbackBody.contains("setFloatingBar"))
    }

    // ---------------------------------------------------- 실제 JS 동작

    /** 아래쪽 `닫기`: 아래쪽만 내려가고 위쪽 화면 바는 그대로다 — 이번 제보의 핵심. */
    @Test
    fun bottomCloseHidesOnlyTheBottomBarAndLeavesTheTopBarRunning() {
        wire()
        js("window.toggleFloatBar(true)")
        assertTrue(shown())
        assertTrue(serviceOn())
        assertEquals("[true]", calls())

        js("window.closeBottomFloatBar()")

        assertFalse("아래쪽 바는 닫혀야 합니다", shown())
        assertEquals("아래쪽 닫기는 네이티브를 부르면 안 됩니다", "[true]", calls())
        assertTrue("위쪽 화면 바는 그대로 떠 있어야 합니다", serviceOn())
    }

    /** 첫 화면 `플로팅 바` 버튼: 위·아래를 함께 켜고, 다시 누르면 함께 끈다. */
    @Test
    fun toolbarButtonTurnsBothBarsOnAndOffTogether() {
        wire()
        js("window.toggleFloatBar()")
        assertTrue(shown())
        assertEquals("[true]", calls())

        js("window.toggleFloatBar()")
        assertFalse(shown())
        assertEquals("[true,false]", calls())
    }

    /** 화면 위 바를 못 켜는 경우(권한 없음·PRO 아님)에는 아래쪽 바도 뜨지 않는다. */
    @Test
    fun toolbarButtonLeavesTheBottomBarHiddenWhenTheOverlayIsRefused() {
        wire()
        js("__setAllow(false)")
        js("window.toggleFloatBar()")
        assertFalse(shown())
        assertEquals("[true]", calls())
    }

    /** 아래쪽만 닫아 둔 상태에서 플로팅 바 버튼을 누르면 위·아래를 함께 내린다. */
    @Test
    fun toolbarButtonClosesBothWhenOnlyTheBottomBarWasClosed() {
        wire()
        js("window.toggleFloatBar(true)")
        js("window.closeBottomFloatBar()")
        assertFalse(shown())

        js("window.toggleFloatBar()")
        assertFalse(shown())
        assertEquals("[true,false]", calls())
        assertFalse(serviceOn())
    }

    /** 페이지에 적힌 그 버튼을 그대로 눌러도 아래쪽만 닫힌다(마크업·배선·함수를 한 번에 확인). */
    @Test
    fun tappingTheBottomCloseButtonKeepsTheTopBarRunning() {
        wire()
        js("window.toggleFloatBar(true)")
        assertEquals("[true]", calls())

        js("window.__bottomCloseClick()")

        assertFalse("눌린 아래쪽 바는 닫힌다", shown())
        assertEquals("버튼 한 번에 네이티브를 부르면 안 된다", "[true]", calls())
        assertTrue("위쪽 화면 바는 그대로다", serviceOn())
    }

    /** 옛 페이지(아래쪽 전용 함수가 없는 페이지)에서도 닫기는 아래쪽만 닫는다. */
    @Test
    fun wireProvidesBottomCloseForOlderPages() {
        js("window.closeBottomFloatBar = undefined")
        wire()
        js("__setService(true)")
        assertNotNull(js("typeof window.closeBottomFloatBar"))
        js("window.closeBottomFloatBar()")
        assertFalse(shown())
        assertEquals("[]", calls())
        assertTrue(serviceOn())
    }

    /**
     * Nashorn 은 `javax.script` 를 쓰는데 안드로이드 `android.jar` 에는 그 패키지가 없어
     * 컴파일이 막힌다. 단위 테스트는 JVM 위에서 도니 리플렉션으로 그대로 쓴다.
     */
    private class Js {
        private val engine: Any
        private val evalMethod: java.lang.reflect.Method
        private val putMethod: java.lang.reflect.Method

        init {
            val factoryClass = Class.forName("org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory")
            val factory = factoryClass.getConstructor().newInstance()
            engine = factoryClass.getMethod("getScriptEngine", Array<String>::class.java)
                .invoke(factory, arrayOf("--language=es6"))
            val scriptEngine = Class.forName("javax.script.ScriptEngine")
            evalMethod = scriptEngine.getMethod("eval", String::class.java)
            putMethod = scriptEngine.getMethod("put", String::class.java, Any::class.java)
        }

        fun eval(script: String): Any? = evalMethod.invoke(engine, script)

        fun put(name: String, value: Any) {
            putMethod.invoke(engine, name, value)
        }
    }
}

/**
 * 브리지 쪽 계약 — 두 바를 함께 끄는 유일한 길은 `setFloatingBar(false)` 이고,
 * 아래쪽 `닫기` 는 그 메서드를 부르지 않으므로 위쪽 바(Prefs·서비스)는 그대로 남는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FloatingBarNativeContractTest {

    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Test
    fun floatingBarOnFollowsTheSavedSwitchAndTheRunningService() {
        val toggle = FloatingBarToggle(Robolectric.buildActivity(MainActivity::class.java).setup().get())
        Prefs.setFloatEnabled(app, false)
        assertFalse(toggle.floatingBarOn())

        Prefs.setFloatEnabled(app, true)
        assertFalse("서비스가 안 떠 있으면 false", toggle.floatingBarOn())

        FloatingBarService.isRunning = true
        try {
            assertTrue("설정이 켜져 있고 서비스가 떠 있으면 true", toggle.floatingBarOn())
        } finally {
            FloatingBarService.isRunning = false
        }
    }

    /** `setFloatingBar(false)` 만이 설정을 내리고 서비스를 멈춘다(플로팅 바 버튼이 쓰는 길). */
    @Test
    fun onlySetFloatingBarFalseStopsTheService() {
        ShadowSettings.setCanDrawOverlays(true)
        val toggle = FloatingBarToggle(Robolectric.buildActivity(MainActivity::class.java).setup().get())
        Prefs.setFloatEnabled(app, true)

        toggle.setFloatingBar(false)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()

        assertFalse("setFloatingBar(false) 는 설정을 내린다", Prefs.floatEnabled(app))
        assertNotNull("setFloatingBar(false) 는 서비스를 멈춘다", shadowOf(app).nextStoppedService)
    }
}
