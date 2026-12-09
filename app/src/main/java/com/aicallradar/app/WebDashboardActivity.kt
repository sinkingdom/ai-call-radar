package com.aicallradar.app

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import com.aicallradar.app.data.DashboardUrl
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.ZoneLocator

/** 8082 등에 배포된 실시간 공유 지도를 앱 안에서 연다. */
class WebDashboardActivity : Activity() {

    private lateinit var web: WebView

    private var locationWatcher: (() -> Unit)? = null
    private var pageReady = false
    private var pushedLat = Double.NaN
    private var pushedLng = Double.NaN

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_web)
        web = findViewById(R.id.webView)
        findViewById<TextView>(R.id.btnClose).setOnClickListener { finish() }

        web.setBackgroundColor(0xFF0B0F17.toInt())
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.cacheMode = WebSettings.LOAD_DEFAULT
        web.settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        // 웹 페이지의 navigator.geolocation 도 받아 준다(카카오맵이 내 위치로 열리도록).
        web.settings.setGeolocationEnabled(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            web.settings.safeBrowsingEnabled = true
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                // 앱 위치 권한은 이미 받은 상태이므로 웹뷰 쪽 허용 창은 묻지 않고 통과시킨다.
                callback?.invoke(origin, true, false)
            }
        }

        // 웹 대시보드의 '플로팅 바' 버튼도 진짜 화면 위 바를 켜고 끈다.
        try {
            web.addJavascriptInterface(FloatingBarToggle(this), FloatingBarToggle.NAME)
        } catch (_: Exception) {
        }

        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                pageReady = true
                // 페이지가 다 뜨면 지금 잡힌 좌표를 한 번 밀어 넣어 지도 중심을 내 위치로 옮긴다.
                pushLocation(force = true)
                try {
                    web.evaluateJavascript(FloatingBarToggle.WIRE_JS, null)
                } catch (_: Exception) {
                }
            }
        }

        val base = Prefs.serverUrl(this).trim().trimEnd('/')
        if (base.isEmpty()) {
            finish()
            return
        }
        // 앱이 이미 알고 있는 좌표를 붙여 연다(캐시 좌표라도 없으면 지도는 기본 강남 중심으로 뜬다).
        val loc = ZoneLocator.lastLocation(this)
        web.loadUrl(DashboardUrl.build(base, loc?.first, loc?.second))

        // 페이지가 열려 있는 동안 새 좌표가 들어오면 지도 마커를 옮긴다.
        val watcher: () -> Unit = { pushLocation(force = false) }
        locationWatcher = watcher
        ZoneLocator.addWatcher(watcher)
    }

    override fun onResume() {
        super.onResume()
        // 이 화면이 떠 있는 동안이 '화면 표시 중' 이므로 위치 요청을 유지한다.
        ZoneLocator.startVisible(this)
        pushLocation(force = true)
    }

    override fun onPause() {
        ZoneLocator.stopVisible()
        super.onPause()
    }

    /** 현재 좌표를 페이지의 `aicallSetMyLocation(lat, lng)` 로 넘긴다. */
    private fun pushLocation(force: Boolean) {
        if (!pageReady) return
        val loc = ZoneLocator.lastLocation(this) ?: return
        if (!force && !pushedLat.isNaN() && !pushedLng.isNaN()) {
            val moved = Math.abs(loc.first - pushedLat) + Math.abs(loc.second - pushedLng)
            if (moved < 0.00005) return // 5m 미만 변화는 다시 그리지 않는다
        }
        pushedLat = loc.first
        pushedLng = loc.second
        val js = "window.aicallSetMyLocation&&window.aicallSetMyLocation(" +
            loc.first + "," + loc.second + ");"
        try {
            web.evaluateJavascript(js, null)
        } catch (_: Exception) {
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && web.canGoBack()) {
            web.goBack()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        locationWatcher?.let { ZoneLocator.removeWatcher(it) }
        locationWatcher = null
        try {
            web.destroy()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }
}
