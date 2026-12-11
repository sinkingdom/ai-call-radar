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
         * 페이지의 `toggleFloatBar` 를 감싸, 첫 화면 `플로팅 바` 버튼이 위·아래 바를 함께 켜고 끄게 한다.
         *
         * v1.0.27 — 아래쪽 페이지 바(`#floatBar`)의 `닫기` 는 페이지의 `closeBottomFloatBar()` 가 맡아
         * 아래쪽만 닫는다. v1.0.26까지는 그 버튼도 `toggleFloatBar(false)` 를 불러 이 감싼 함수를 타고
         * `setFloatingBar(false)` → `stopService` 로 이어져, 하나를 끄면 위·아래가 함께 꺼졌다
         * (사용자 제보: "하나 끄니까 다 꺼지는데?"). 그래서 아래쪽 닫기는 이 스크립트를 거치지 않는다.
         *
         * 토글은 위·아래 중 하나라도 떠 있으면 둘 다 내린다 — 두 바의 상태를 한 버튼으로 맞춘다.
         */
        val WIRE_JS = """
(function(){
  try {
    if (window.__aicallFloatWired) return;
    var orig = window.toggleFloatBar;
    function nativeOn(){
      try {
        if (window.$NAME && typeof window.$NAME.floatingBarOn === 'function') return !!window.$NAME.floatingBarOn();
      } catch (e) {}
      return false;
    }
    window.toggleFloatBar = function(force){
      var el = document.getElementById('floatBar');
      var cssOn = !!(el && el.classList && el.classList.contains('show'));
      var on = nativeOn();
      var show = (typeof force === 'boolean') ? force : !(cssOn || on);
      // 이미 위·아래 모두 꺼져 있으면 서비스를 건드리지 않고 아래쪽만 정리한다(괜한 "껐어요" 알림 방지).
      if (!show && !on) { if (orig) orig(show); return; }
      var ok = show;
      try { if (window.$NAME) ok = window.$NAME.setFloatingBar(show); } catch (e) {}
      if (show && !ok) return;
      if (orig) orig(show);
    };
    // 아래쪽 바 닫기 — 페이지에 그 함수가 없는 옛 페이지에서도 아래쪽만 닫히도록 대신 만들어 둔다.
    // 여기서는 절대 setFloatingBar 를 부르지 않는다(위쪽 화면 바 유지).
    if (typeof window.closeBottomFloatBar !== 'function') {
      window.closeBottomFloatBar = function(){
        var el = document.getElementById('floatBar');
        if (el && el.classList) el.classList.remove('show');
      };
    }
    window.__aicallFloatWired = 1;
    try { if (typeof window.syncCallAlertBtn === 'function') window.syncCallAlertBtn(); } catch (e) {}
  } catch (e) {}
})();
"""
    }
}
