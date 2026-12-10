package com.aicallradar.app

import android.app.Activity
import android.webkit.JavascriptInterface
import android.widget.Toast
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.TrialManager

/**
 * 첫 화면(웹 레이더)의 `플로팅 바` 버튼과 **진짜 화면 위 바**를 잇는 다리.
 *
 * v1.0.11 — 설정 화면의 플로팅 바 스위치를 없애고, 첫 화면 버튼 하나로 켜고 끈다.
 * 앱 안 웹뷰에서만 붙으므로, 폰 브라우저로 연 페이지에서는 예전처럼 페이지 안의 바만 뜬다.
 */
class FloatingBarToggle(private val activity: Activity) {

    /**
     * 켜기/끄기. 앱이 켜지 못하는 이유(PRO 아님·'다른 앱 위에 표시' 권한 없음)면 false 를 돌려주고,
     * 페이지 쪽은 그때 페이지 안의 바도 띄우지 않는다.
     */
    @JavascriptInterface
    fun setFloatingBar(on: Boolean): Boolean {
        val pro = TrialManager.isPro(activity)
        val overlay = AppPermissions.overlay(activity)
        activity.runOnUiThread {
            when {
                !pro -> toast("플로팅 바는 PRO 기능입니다. 무료 체험 중이거나 지인 코드를 등록하면 쓸 수 있어요")
                on && !overlay -> {
                    toast("'다른 앱 위에 표시' 권한을 먼저 허용해 주세요")
                    AppPermissions.openOverlay(activity)
                }
                else -> {
                    Prefs.setFloatEnabled(activity, on)
                    if (on) FloatingBarService.start(activity) else FloatingBarService.stop(activity)
                    toast(if (on) "플로팅 바를 켰어요" else "플로팅 바를 껐어요")
                }
            }
        }
        return pro && (!on || overlay)
    }

    /** 지금 화면 위 바가 떠 있는지(페이지가 버튼 모양을 맞출 때 쓴다). */
    @JavascriptInterface
    fun floatingBarOn(): Boolean = Prefs.floatEnabled(activity) && FloatingBarService.isRunning

    /**
     * 첫 화면의 `🔔 알림 켜짐 / 🔕 알림 꺼짐` 버튼 — 상단 콜 알림만 끄고 켠다(v1.0.20).
     *
     * 레이더·수신 콜 수집·운행일지·복귀 교통편 알림은 이 값과 무관하게 그대로 돈다.
     * ⚙️ 설정 화면의 같은 스위치와 `Prefs` 하나를 같이 본다(양방향 동기화).
     */
    /** 카카오T 프로 기사인가 — 프리미엄 콜까지 순번에 넣는지(설정 화면과 같은 값, v1.0.21). */
    @JavascriptInterface
    fun proDriver(): Boolean = Prefs.driverPro(activity)

    /** 로지·콜마너 법인 기사인가 — 법인 콜까지 순번에 넣는지. */
    @JavascriptInterface
    fun corpDriver(): Boolean = Prefs.driverCorp(activity)

    @JavascriptInterface
    fun setProDriver(on: Boolean): Boolean {
        Prefs.setDriverPro(activity, on)
        activity.runOnUiThread {
            toast(if (on) "카카오T 프로 기사 · 프리미엄 콜까지 순번에 넣습니다" else "일반 기사 기준 · 프리미엄 콜은 순번에서 뺍니다")
        }
        return Prefs.driverPro(activity)
    }

    @JavascriptInterface
    fun setCorpDriver(on: Boolean): Boolean {
        Prefs.setDriverCorp(activity, on)
        activity.runOnUiThread {
            toast(if (on) "법인 기사 · 법인 콜까지 순번에 넣습니다" else "일반 기사 기준 · 법인 콜은 순번에서 뺍니다")
        }
        return Prefs.driverCorp(activity)
    }

    @JavascriptInterface
    fun callAlertsOn(): Boolean = Prefs.callAlertsEnabled(activity)

    @JavascriptInterface
    fun setCallAlerts(on: Boolean): Boolean {
        Prefs.setCallAlertsEnabled(activity, on)
        if (!on) Notifier.clearCallAlerts(activity)
        activity.runOnUiThread {
            toast(if (on) "상단 콜 알림을 켰어요" else "상단 콜 알림을 껐어요 · 수신 콜은 그대로 쌓입니다")
        }
        return Prefs.callAlertsEnabled(activity)
    }

    private fun toast(message: String) {
        try {
            Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
        }
    }

    companion object {
        /** 웹뷰에 붙이는 이름 — 페이지 스크립트가 `window.AICallRadarNative` 로 부른다. */
        const val NAME = "AICallRadarNative"

        /**
         * 페이지의 `toggleFloatBar` 를 감싸, 같은 버튼이 화면 위 바를 켜고 끄게 한다.
         * 페이지에 그 함수가 없어도 새로 만들어 두므로 버튼은 그대로 동작한다.
         */
        val WIRE_JS = """
(function(){
  try {
    if (window.__aicallFloatWired) return;
    var orig = window.toggleFloatBar;
    window.toggleFloatBar = function(force){
      var el = document.getElementById('floatBar');
      var show = (typeof force === 'boolean') ? force : !(el && el.classList.contains('show'));
      var ok = show;
      try { if (window.$NAME) ok = window.$NAME.setFloatingBar(show); } catch (e) {}
      if (show && !ok) return;
      if (orig) return orig(force);
    };
    window.__aicallFloatWired = 1;
    try { if (typeof window.syncCallAlertBtn === 'function') window.syncCallAlertBtn(); } catch (e) {}
  } catch (e) {}
})();
"""
    }
}
