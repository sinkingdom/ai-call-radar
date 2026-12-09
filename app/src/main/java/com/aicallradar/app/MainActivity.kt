package com.aicallradar.app

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.CallLogStore
import com.aicallradar.app.data.DashboardUrl
import com.aicallradar.app.data.DrivingLogRepository
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.RideTotals
import com.aicallradar.app.data.ShiftClock
import com.aicallradar.app.data.TrialManager
import com.aicallradar.app.data.ZoneCatalog
import com.aicallradar.app.data.ZoneLocator
import java.text.NumberFormat
import java.util.Locale

/**
 * AI 콜레이더 첫 화면 — 앱을 열면 바로 실시간 레이더 지도가 뜬다.
 *
 * 위에서부터: 헤더(AI 콜레이더 · PRO 뱃지 · ⚙️) → 권한 안내 배너(꺼졌을 때만)
 * → 오늘 순수익·실시간 감시 상태 요약 바 → 지도(WebView) / 수신 콜 / 운행일지 → 하단 3탭 바.
 *
 * 설정 항목(권한·플로팅 바·PRO 코드·약관)은 [SettingsActivity] 로 모두 옮겼다.
 */
class MainActivity : Activity() {

    private lateinit var tvTier: TextView
    private lateinit var permBanner: View
    private lateinit var tvPermBanner: TextView

    private lateinit var tvWatchStatus: TextView
    private lateinit var tvZoneName: TextView
    private lateinit var tvZoneDesc: TextView
    private lateinit var tvTodayNet: TextView
    private lateinit var tvToday: TextView

    private lateinit var pageRadar: View
    private lateinit var pageCalls: View
    private lateinit var pageLog: View
    private lateinit var tabRadar: TextView
    private lateinit var tabCalls: TextView
    private lateinit var tabLog: TextView

    private lateinit var web: WebView
    private lateinit var tvMapLoading: TextView
    private lateinit var mapError: View
    private lateinit var tvMapError: TextView

    private lateinit var logbook: LogbookPanel
    private lateinit var callsPanel: CallsPanel

    /** 메인 화면 탭 — 500m 레이더(지도) · 수신 콜 · 운행일지. */
    private enum class Tab { RADAR, CALLS, LOG }

    private var currentTab = Tab.RADAR

    private var pageReady = false
    private var mapFailed = false
    private var pushedLat = Double.NaN
    private var pushedLng = Double.NaN
    private var locationWatcher: (() -> Unit)? = null

    private val handler = Handler(Looper.getMainLooper())
    private val wonFmt = NumberFormat.getNumberInstance(Locale.KOREA)

    private val tick = object : Runnable {
        override fun run() {
            when (currentTab) {
                Tab.LOG -> logbook.refreshAll()
                Tab.CALLS -> callsPanel.refreshAll()
                Tab.RADAR -> {
                    renderHeader()
                    renderSummary()
                }
            }
            handler.postDelayed(this, TICK_MS)
        }
    }

    private val mapTimeout = Runnable {
        if (!pageReady && !isFinishing) {
            showMapError("응답이 늦어요. 네트워크를 확인하고 다시 시도해 주세요")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        Notifier.ensureChannels(this)
        Prefs.ensureDeviceId(this)

        bindViews()
        setupHeader()
        setupTabs()
        setupMap()

        renderHeader()
        renderSummary()
        updatePermissionBanner()

        // 위치가 새로 들어오면 요약 바와 지도 마커를 바로 다시 그린다.
        val watcher: () -> Unit = {
            renderSummary()
            pushLocation(force = false)
        }
        locationWatcher = watcher
        ZoneLocator.addWatcher(watcher)
    }

    override fun onResume() {
        super.onResume()
        // 화면을 보는 동안 GPS·NETWORK 로 최신 좌표를 주기적으로 받는다(8초 간격).
        ZoneLocator.startVisible(this)
        renderHeader()
        renderSummary()
        updatePermissionBanner()
        logbook.refreshAll(force = true)
        callsPanel.refreshAll(force = true)
        handler.removeCallbacks(tick)
        handler.post(tick)
        try {
            web.onResume()
        } catch (_: Exception) {
        }
        if (mapFailed) loadMap()
        // 설정에서 반경·감시 앱을 바꿔 돌아왔으면 지도에 바로 반영한다.
        if (pageReady) applyRadarHud()
        pushLocation(force = true)
        // 앱을 보고 있는 동안에도 내 주변 콜 알림이 돌게 한다(PRO · 알림 켜짐일 때만).
        if (Prefs.pushEnabled(this)) NearbyPoller.ensureStarted(this)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        handler.removeCallbacks(mapTimeout)
        ZoneLocator.stopVisible()
        try {
            web.onPause()
        } catch (_: Exception) {
        }
        super.onPause()
    }

    override fun onDestroy() {
        locationWatcher?.let { ZoneLocator.removeWatcher(it) }
        locationWatcher = null
        handler.removeCallbacks(mapTimeout)
        try {
            web.destroy()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    override fun onBackPressed() {
        if (currentTab != Tab.RADAR) {
            selectTab(Tab.RADAR)
            return
        }
        super.onBackPressed()
    }

    // ---------------------------------------------------------------- bind

    private fun bindViews() {
        tvTier = findViewById(R.id.tvTier)
        permBanner = findViewById(R.id.permBanner)
        tvPermBanner = findViewById(R.id.tvPermBanner)

        tvWatchStatus = findViewById(R.id.tvWatchStatus)
        tvZoneName = findViewById(R.id.tvZoneName)
        tvZoneDesc = findViewById(R.id.tvZoneDesc)
        tvTodayNet = findViewById(R.id.tvTodayNet)
        tvToday = findViewById(R.id.tvToday)

        pageRadar = findViewById(R.id.pageRadar)
        pageCalls = findViewById(R.id.pageCalls)
        pageLog = findViewById(R.id.pageLog)
        tabRadar = findViewById(R.id.tabRadar)
        tabCalls = findViewById(R.id.tabCalls)
        tabLog = findViewById(R.id.tabLog)

        web = findViewById(R.id.webView)
        tvMapLoading = findViewById(R.id.tvMapLoading)
        mapError = findViewById(R.id.mapError)
        tvMapError = findViewById(R.id.tvMapError)
        findViewById<TextView>(R.id.btnMapRetry).setOnClickListener { loadMap() }
    }

    private fun setupHeader() {
        val openSettings = View.OnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<View>(R.id.btnSettings).setOnClickListener(openSettings)
        permBanner.setOnClickListener(openSettings)
        // PRO 뱃지를 눌러도 설정(이용권 상태)으로 간다.
        tvTier.setOnClickListener(openSettings)
        // 오늘 순수익을 누르면 운행일지로 바로 넘어간다.
        findViewById<View>(R.id.hudToday).setOnClickListener { selectTab(Tab.LOG) }
    }

    // ----------------------------------------------------------- tabs

    private fun setupTabs() {
        logbook = LogbookPanel(this)
        logbook.setup()
        callsPanel = CallsPanel(this)
        callsPanel.setup()
        tabRadar.setOnClickListener { selectTab(Tab.RADAR) }
        tabCalls.setOnClickListener { selectTab(Tab.CALLS) }
        tabLog.setOnClickListener { selectTab(Tab.LOG) }
        selectTab(Tab.RADAR)
    }

    private fun selectTab(tab: Tab) {
        currentTab = tab
        pageRadar.visibility = if (tab == Tab.RADAR) View.VISIBLE else View.GONE
        pageCalls.visibility = if (tab == Tab.CALLS) View.VISIBLE else View.GONE
        pageLog.visibility = if (tab == Tab.LOG) View.VISIBLE else View.GONE
        styleTab(tabRadar, tab == Tab.RADAR)
        styleTab(tabCalls, tab == Tab.CALLS)
        styleTab(tabLog, tab == Tab.LOG)
        when (tab) {
            Tab.LOG -> logbook.refreshAll(force = true)
            Tab.CALLS -> callsPanel.refreshAll(force = true)
            Tab.RADAR -> {
                renderSummary()
                pushLocation(force = true)
            }
        }
    }

    private fun styleTab(tab: TextView, on: Boolean) {
        tab.setTextColor(getColor(if (on) R.color.accent else R.color.muted))
        tab.background = if (on) getDrawable(R.drawable.bg_chip_on) else null
    }

    // --------------------------------------------------------------- header

    private fun renderHeader() {
        val status = TrialManager.status(this)
        tvTier.text = status.badge
        val colorRes = when (status.tier) {
            TrialManager.Tier.VIP -> R.color.accent
            TrialManager.Tier.TRIAL -> R.color.good
            TrialManager.Tier.BASIC -> R.color.muted
        }
        tvTier.setTextColor(getColor(colorRes))
        tvTier.background = getDrawable(if (status.isPro) R.drawable.bg_pill_good else R.drawable.bg_chip_off)
    }

    private fun updatePermissionBanner() {
        val missing = AppPermissions.missingLabels(this)
        if (missing.isEmpty()) {
            permBanner.visibility = View.GONE
        } else {
            permBanner.visibility = View.VISIBLE
            tvPermBanner.text = "권한 설정이 필요해요 (" + missing.joinToString("·") + ") · 켜기 →"
        }
    }

    // -------------------------------------------------------------- summary

    private fun renderSummary() {
        val now = System.currentTimeMillis()

        renderWatchStatus()
        renderZoneLine(now)

        val today = ShiftClock.shiftDate(now)
        val totals = RideTotals.of(DrivingLogRepository.byShift(this, today))
        tvTodayNet.text = "오늘 순수익 " + won(totals.net)
        tvToday.text = if (totals.count > 0) {
            "콜 " + totals.count + "건 · 평균 " + won(totals.net / totals.count)
        } else {
            "콜 0건"
        }
    }

    /** 지금 감시가 실제로 돌고 있는지 — 꺼진 것이 있으면 그 이유를 먼저 보여 준다. */
    private fun renderWatchStatus() {
        val a11y = AppPermissions.accessibility(this)
        val hasLoc = AppPermissions.location(this)
        val gpsOn = ZoneLocator.isLocationEnabled(this)
        val (text, color) = when {
            !a11y && !hasLoc -> "● 접근성·위치 권한이 꺼져 있어요" to R.color.warn
            !a11y -> "● 접근성 서비스가 꺼져 있어요" to R.color.warn
            !hasLoc -> "● 위치 권한이 꺼져 있어요" to R.color.warn
            !gpsOn -> "● 휴대폰 위치(GPS)가 꺼져 있어요" to R.color.warn
            else -> "● 실시간 감시 중" to R.color.accent
        }
        tvWatchStatus.text = text
        tvWatchStatus.setTextColor(getColor(color))
    }

    private fun renderZoneLine(now: Long) {
        val last15 = CallLogStore.recent(this, 200)
            .count { now - it.receivedAt <= 15L * 60L * 1000L }

        val loc = ZoneLocator.lastLocation(this)
        val nearest = loc?.let { ZoneCatalog.nearest(it.first, it.second) }
        val zone = nearest?.takeIf { it.second <= 3000.0 }?.first
        if (loc != null && zone != null) {
            val distance = ZoneCatalog.distanceMeters(loc.first, loc.second, zone)
            tvZoneName.text = zone.name + " · " + fmtDistance(distance)
            tvZoneDesc.text = "반경 500m · 15분 " + last15 + "건" + freshnessSuffix()
        } else if (nearest != null) {
            tvZoneName.text = "강남 스팟 밖 · " + nearest.first.name + " " + fmtDistance(nearest.second)
            tvZoneDesc.text = "반경 500m · 15분 " + last15 + "건"
        } else {
            tvZoneName.text = "위치 확인 중"
            tvZoneDesc.text = when {
                !AppPermissions.location(this) -> "위치를 허용하면 내 500m 레이더가 표시됩니다"
                !ZoneLocator.isLocationEnabled(this) -> "휴대폰 위치(GPS)를 켜 주세요"
                else -> "GPS 좌표를 받는 중입니다. 잠시만 기다려 주세요"
            }
        }
    }

    /** 좌표가 언제 잡힌 것인지 — 오래된 캐시 좌표면 화면에서도 알 수 있게. */
    private fun freshnessSuffix(): String {
        val at = ZoneLocator.lastFixAt()
        if (at <= 0L) return ""
        val age = System.currentTimeMillis() - at
        return when {
            age < 60_000L -> " · 방금 위치"
            age < 60L * 60_000L -> " · " + (age / 60_000L) + "분 전 위치"
            else -> " · " + (age / (60L * 60_000L)) + "시간 전 위치"
        }
    }

    // ------------------------------------------------------------------ map

    private fun setupMap() {
        web.setBackgroundColor(0xFF0B0F17.toInt())
        val s = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.cacheMode = WebSettings.LOAD_DEFAULT
        s.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        // 페이지의 navigator.geolocation 도 받아 준다(내 위치에서 지도가 열리도록).
        s.setGeolocationEnabled(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            s.safeBrowsingEnabled = true
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                callback?.invoke(origin, true, false)
            }
        }

        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                pageReady = true
                mapFailed = false
                handler.removeCallbacks(mapTimeout)
                tvMapLoading.visibility = View.GONE
                mapError.visibility = View.GONE
                applyRadarHud()
                pushLocation(force = true)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request == null || request.isForMainFrame) {
                    showMapError("네트워크 연결을 확인하고 다시 시도해 주세요")
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: android.webkit.WebResourceResponse?
            ) {
                if (request == null || request.isForMainFrame) {
                    showMapError("레이더 서버가 응답하지 않아요 (HTTP " + (errorResponse?.statusCode ?: 0) + ")")
                }
            }
        }

        loadMap()
    }

    private fun loadMap() {
        val base = Prefs.serverUrl(this).trim().trimEnd('/')
        if (base.isEmpty()) {
            showMapError("레이더 서버 주소가 설정되지 않았습니다")
            return
        }
        pageReady = false
        mapFailed = false
        mapError.visibility = View.GONE
        tvMapLoading.visibility = View.VISIBLE
        handler.removeCallbacks(mapTimeout)
        handler.postDelayed(mapTimeout, MAP_TIMEOUT_MS)

        // 앱이 이미 알고 있는 좌표를 붙여 연다(캐시 좌표라도 없으면 지도는 기본 강남 중심으로 뜬다).
        val loc = ZoneLocator.lastLocation(this)
        web.loadUrl(DashboardUrl.build(base, loc?.first, loc?.second, Prefs.distLimitMeters(this)))
    }

    private fun showMapError(message: String) {
        mapFailed = true
        pageReady = false
        tvMapLoading.visibility = View.GONE
        tvMapError.text = message
        mapError.visibility = View.VISIBLE
    }

    /**
     * 앱 안에서 여는 지도는 '레이더 HUD' 화면이라 웹 페이지의 자체 헤더·탭·콜 앱 칩은 감춘다.
     * 감시 앱·탐색 반경은 ⚙️ 설정 값을 그대로 넘긴다 — 끈 앱은 지도에서도 빠진다.
     */
    private fun applyRadarHud() {
        try {
            web.evaluateJavascript(radarHudJs(), null)
        } catch (_: Exception) {
        }
    }

    /** 페이지에 넘길 HUD 스크립트 — 앱 목록·반경·감춰야 할 다른 앱 이름을 설정값으로 채운다. */
    private fun radarHudJs(): String {
        val apps = DashboardUrl.appsJson(Prefs.enabledApps(this))
        val radius = Prefs.distLimitMeters(this)
        val offLabels = CallApp.values()
            .filter { !Prefs.isAppEnabled(this, it.id) }
            .joinToString(",") { "'" + it.label + "'" }
        return """
(function(){
  try {
    var apps = $apps;
    var radius = $radius;
    if (!document.getElementById('aicallHudStyle')) {
      var st = document.createElement('style');
      st.id = 'aicallHudStyle';
      st.textContent = 'header,.tabs,.app-bar{display:none!important}.wrap{padding-top:6px!important}';
      document.head.appendChild(st);
    }
    try { localStorage.setItem('aicall_apps', JSON.stringify(apps)); } catch (e) {}
    try { if (typeof selectedApps !== 'undefined') { selectedApps = apps; } } catch (e) {}
    try { if (typeof setRadius === 'function') { setRadius(radius); } } catch (e) {}
    if (typeof render === 'function') { render(); }
    // 감시를 끈 앱의 이름이 남은 안내 문구는 감춘다(켜 둔 앱 언급은 그대로 둔다).
    var off = [$offLabels];
    if (off.length) {
      var nodes = document.querySelectorAll('.ai-alert div');
      for (var i = 0; i < nodes.length; i++) {
        var t = nodes[i].textContent || '';
        if (t.length < 120) {
          for (var j = 0; j < off.length; j++) {
            if (t.indexOf(off[j]) >= 0) { nodes[i].style.display = 'none'; break; }
          }
        }
      }
    }
  } catch (e) {}
})();
"""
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

    // ------------------------------------------------------------- helpers

    private fun won(value: Int): String = wonFmt.format(value) + "원"

    private fun fmtDistance(meters: Double): String =
        if (meters < 1000) meters.toInt().toString() + "m"
        else String.format(Locale.KOREA, "%.1fkm", meters / 1000)

    companion object {
        private const val TICK_MS = 4000L
        private const val MAP_TIMEOUT_MS = 12_000L
    }
}
