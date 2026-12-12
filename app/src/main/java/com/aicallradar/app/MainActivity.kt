package com.aicallradar.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.DashboardUrl
import com.aicallradar.app.data.LogCleanup
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.TrialManager
import com.aicallradar.app.data.ZoneLocator

/**
 * AI 콜레이더 첫 화면 — 앱을 열면 바로 실시간 레이더 지도가 뜬다.
 *
 * 위에서부터: 헤더(AI 콜레이더 · PRO 뱃지 · ⚙️) → 권한·GPS 배너(꺼졌을 때만)
 * → 지도(WebView) / 수신 콜 / 운행일지 → 하단 3탭 바.
 *
 * 동네·반경·실수신 순번(추정)·추천 스팟은 웹의 첫 통합 카드 하나가 맡는다 — 예전 상단의
 * '오늘 순수익·감시 상태' 요약 바는 운행일지와 중복이라 없앴다(오늘 순수익은 운행일지 탭에 있다).
 *
 * 설정 항목(권한·플로팅 바·PRO 코드·약관)은 [SettingsActivity] 로 모두 옮겼다.
 *
 * 네 가지 필수 권한(위치·알림·접근성·다른 앱 위에 표시)이 다 켜지기 전에는
 * 레이더 탭을 권한 온보딩 가람막([PermissionOnboarding])으로 덮고, 지도는 띄우지 않는다.
 * 앱을 열 때·권한 설정에서 돌아올 때마다 안내 다이얼로그도 다시 띄운다('나중에'는 잠시만 유예).
 */
class MainActivity : Activity() {

    private lateinit var tvTier: TextView
    private lateinit var permBanner: View
    private lateinit var tvPermBanner: TextView

    private lateinit var pageRadar: View
    private lateinit var pageCalls: View
    private lateinit var pageLog: View
    private lateinit var pageAnalysis: View
    private lateinit var tabRadar: TextView
    private lateinit var tabCalls: TextView
    private lateinit var tabLog: TextView
    private lateinit var tabAnalysis: TextView

    private lateinit var web: WebView
    private lateinit var tvMapLoading: TextView
    private lateinit var mapError: View
    private lateinit var tvMapError: TextView
    private lateinit var tvAnalysisLoading: TextView
    private lateinit var analysisError: View
    private lateinit var tvAnalysisError: TextView

    private lateinit var logbook: LogbookPanel
    private lateinit var callsPanel: CallsPanel

    /** 메인 화면 탭 — 500m 레이더(지도) · 수신 콜 · 운행일지 · 구역 분석. */
    private enum class Tab { RADAR, CALLS, LOG, ANALYSIS }

    private var currentTab = Tab.RADAR

    private var pageReady = false
    private var mapFailed = false
    private var mapLoadRequested = false
    private var pushedLat = Double.NaN
    private var pushedLng = Double.NaN
    private var locationWatcher: (() -> Unit)? = null

    /** 권한 온보딩 가람막 — 레이더 탭 본문 위에 덮인다. */
    private lateinit var radarLock: View
    private lateinit var radarLockBody: LinearLayout
    private var permissionDialog: AlertDialog? = null

    /** 방금 권한 설정을 열고 돌아오는 중 — 돌아오면 다음 권한으로 이어 준다. */
    private var continuingPermissions = false

    private val handler = Handler(Looper.getMainLooper())

    private val tick = object : Runnable {
        override fun run() {
            when (currentTab) {
                Tab.LOG -> logbook.refreshAll()
                Tab.CALLS -> callsPanel.refreshAll()
                Tab.ANALYSIS -> { /* 구역 분석은 웹(8082)이 1분마다 스스로 새로 고친다 */ }
                Tab.RADAR -> {
                    renderHeader()
                    updatePermissionBanner()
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
        setupPermissionOnboarding()
        applyEdgeToEdgeInsets()
        setupMap()

        // v1.0.20 — v1.0.19 까지 쌓인 중복 운행일지·수신 콜 줄을 한 번만 정리한다(화면을 막지 않게 뒤에서).
        Thread {
            try {
                LogCleanup.ensureMigrated(applicationContext)
            } catch (_: Throwable) {
            }
        }.start()

        renderHeader()
        handlePermissionState()

        // 첫 실행·미허용 상태면 잠시 뒤 권한 안내 다이얼로그를 띄운다('나중에'를 누른 동안은 조용).
        handler.postDelayed({ showPermissionDialog() }, 500L)

        // 위치가 새로 들어오면 지도의 내 위치 마커를 바로 다시 그린다.
        val watcher: () -> Unit = {
            pushLocation(force = false)
        }
        locationWatcher = watcher
        ZoneLocator.addWatcher(watcher)

        handleOpenIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) {
            setIntent(intent)
            handleOpenIntent(intent)
        }
    }

    /** 알림(복귀 교통편)에서 열렸으면 운행일지 탭의 복귀 카드를 펼친다. */
    private fun handleOpenIntent(intent: Intent?) {
        val what = intent?.getStringExtra(EXTRA_OPEN) ?: return
        if (what == OPEN_RETURN) {
            intent.removeExtra(EXTRA_OPEN)
            selectTab(Tab.LOG)
            logbook.openReturnCard()
        }
    }

    override fun onResume() {
        super.onResume()
        // 화면을 보는 동안 GPS·NETWORK 로 최신 좌표를 주기적으로 받는다(8초 간격).
        ZoneLocator.startVisible(this)
        renderHeader()
        updatePermissionBanner()
        // 권한 설정에서 돌아왔으면 가람막·다이얼로그·지도를 바로 다시 맞춘다.
        handlePermissionState()
        logbook.refreshAll(force = true)
        callsPanel.refreshAll(force = true)
        handler.removeCallbacks(tick)
        handler.post(tick)
        try {
            web.onResume()
        } catch (_: Exception) {
        }
        if (mapFailed && PermissionOnboarding.allGranted(PermissionOnboarding.granted(this))) loadMap()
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
        dismissPermissionDialog()
        try {
            web.destroy()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    /** 권한 팝업(위치·알림)의 응답 — 바로 다음 단계로 이어 준다. */
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        handler.post { handlePermissionState() }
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

        pageRadar = findViewById(R.id.pageRadar)
        pageCalls = findViewById(R.id.pageCalls)
        pageLog = findViewById(R.id.pageLog)
        pageAnalysis = findViewById(R.id.pageAnalysis)
        tabRadar = findViewById(R.id.tabRadar)
        tabCalls = findViewById(R.id.tabCalls)
        tabLog = findViewById(R.id.tabLog)
        tabAnalysis = findViewById(R.id.tabAnalysis)

        web = findViewById(R.id.webView)
        tvMapLoading = findViewById(R.id.tvMapLoading)
        mapError = findViewById(R.id.mapError)
        tvMapError = findViewById(R.id.tvMapError)
        findViewById<TextView>(R.id.btnMapRetry).setOnClickListener { loadMap() }

        tvAnalysisLoading = findViewById(R.id.tvAnalysisLoading)
        analysisError = findViewById(R.id.analysisError)
        tvAnalysisError = findViewById(R.id.tvAnalysisError)
        findViewById<TextView>(R.id.btnAnalysisRetry).setOnClickListener {
            analysisLoaded = false
            loadAnalysisMap()
        }
    }

    private fun setupHeader() {
        val openSettings = View.OnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<View>(R.id.btnSettings).setOnClickListener(openSettings)
        permBanner.setOnClickListener(openSettings)
        // PRO 뱃지를 눌러도 설정(이용권 상태)으로 간다.
        tvTier.setOnClickListener(openSettings)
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
        tabAnalysis.setOnClickListener { selectTab(Tab.ANALYSIS) }
        selectTab(Tab.RADAR)
    }

    private fun selectTab(tab: Tab) {
        currentTab = tab
        pageRadar.visibility = if (tab == Tab.RADAR) View.VISIBLE else View.GONE
        pageCalls.visibility = if (tab == Tab.CALLS) View.VISIBLE else View.GONE
        pageLog.visibility = if (tab == Tab.LOG) View.VISIBLE else View.GONE
        pageAnalysis.visibility = if (tab == Tab.ANALYSIS) View.VISIBLE else View.GONE
        styleTab(tabRadar, tab == Tab.RADAR)
        styleTab(tabCalls, tab == Tab.CALLS)
        styleTab(tabLog, tab == Tab.LOG)
        styleTab(tabAnalysis, tab == Tab.ANALYSIS)
        when (tab) {
            Tab.LOG -> logbook.refreshAll(force = true)
            Tab.CALLS -> callsPanel.refreshAll(force = true)
            Tab.ANALYSIS -> loadAnalysisMap()
            Tab.RADAR -> {
                updatePermissionBanner()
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

    /**
     * 얇은 배너 하나로 '지금 레이더가 못 도는 이유'만 알린다.
     *  - 권한이 빠졌으면 그 이름을, 권한은 다 켜졌는데 GPS 만 꺼졌으면 그것을 알린다.
     *  - 둘 다 정상이면 배너를 숨긴다 — 동네·반경·순번·추천 스팟은 웹의 첫 통합 카드가 맡는다.
     */
    private fun updatePermissionBanner() {
        val notice = RadarBanner.notice(
            AppPermissions.missingLabels(this),
            !ZoneLocator.isLocationEnabled(this)
        )
        if (notice == null) {
            permBanner.visibility = View.GONE
        } else {
            permBanner.visibility = View.VISIBLE
            tvPermBanner.text = notice
        }
    }

    private fun openLocationSettings() {
        try {
            startActivity(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        } catch (_: Exception) {
            Toast.makeText(this, "휴대폰 설정에서 위치를 켜 주세요", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * targetSdk 35+ 에서는 화면이 시스템 바 밑까지 그려진다(edge-to-edge 강제).
     * 헤더·하단 탭이 상태바·내비게이션 바에 가리지 않도록 안전 영역만큼 안쪽 여백을 준다.
     */
    private fun applyEdgeToEdgeInsets() {
        if (Build.VERSION.SDK_INT < 35) return
        val root = findViewById<View>(R.id.rootMain) ?: return
        root.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
            view.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        root.requestApplyInsets()
    }

    // ------------------------------------------------------- 시작 전 권한 안내

    /** 레이더 탭 위에 권한 가림막을 만들고, 상단 배너를 다시 안내 다이얼로그로 바꾼다. */
    private fun setupPermissionOnboarding() {
        radarLockBody = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(28))
        }
        radarLock = ScrollView(this).apply {
            id = R.id.radarLock
            setBackgroundColor(getColor(R.color.bg))
            isFillViewport = true
            addView(radarLockBody)
        }
        (pageRadar as FrameLayout).addView(
            radarLock,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        // 배너를 누르면: 권한이 빠졌으면 권한 안내를, GPS 만 꺼졌으면 휴대폰 위치 설정을 연다.
        permBanner.setOnClickListener {
            if (AppPermissions.missingLabels(this).isEmpty() && !ZoneLocator.isLocationEnabled(this)) {
                openLocationSettings()
            } else {
                showPermissionDialog(force = true)
            }
        }
    }

    /**
     * 권한이 다 켜졌는지에 따라 가림막·배너·지도를 맞춘다.
     *  - 다 켜짐 : 가림막을 거두고 지도를 띄운다, 다이얼로그는 닫는다.
     *  - 남았음 : 가림막을 그리고, 방금 설정에서 돌아온 참이면 다음 권한을 이어서 묻는다.
     */
    private fun handlePermissionState() {
        val granted = PermissionOnboarding.granted(this)
        val done = PermissionOnboarding.allGranted(granted)

        updatePermissionBanner()
        radarLock.visibility = if (done) View.GONE else View.VISIBLE
        if (!done) fillRadarLock(granted)

        if (done) {
            if (continuingPermissions) {
                Toast.makeText(this, PermissionOnboarding.DONE_TOAST, Toast.LENGTH_LONG).show()
                Prefs.clearPermissionDialogSnooze(this)
            }
            continuingPermissions = false
            dismissPermissionDialog()
            if (!mapLoadRequested || mapFailed) loadMap()
            return
        }
        if (continuingPermissions) showPermissionDialog(force = true)
    }

    private fun fillRadarLock(granted: Map<PermissionOnboarding.Key, Boolean>) {
        val body = radarLockBody
        body.removeAllViews()

        body.addView(label("권한 " + PermissionOnboarding.progressLabel(granted) + " 완료", 11, R.color.accent, true))
        body.addView(
            label(PermissionOnboarding.RADAR_LOCK_TITLE, 18, R.color.text, true).apply {
                setPadding(0, dp(4), 0, dp(6))
            }
        )
        val current = PermissionOnboarding.current(granted)
        body.addView(
            label(
                current?.let { "다음은 " + it.number + "단계 · " + it.title + " — 버튼만 누르면 됩니다." }
                    ?: "아래 단계대로 따라 하면 1분이면 끝나요.",
                11, R.color.muted, false
            )
        )

        for (step in PermissionOnboarding.steps) {
            body.addView(stepCard(step, granted[step.key] == true, step == current))
        }

        body.addView(
            label(PermissionOnboarding.LOCK_FOOTER, 10, R.color.muted, false).apply {
                setPadding(0, dp(12), 0, 0)
            }
        )
    }

    /** 한 단계 카드 — 지금 켜야 할 단계는 강조하고, 켜진 단계는 ✅ 만 남긴다. */
    private fun stepCard(step: PermissionOnboarding.Step, on: Boolean, isCurrent: Boolean): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = getDrawable(if (isCurrent) R.drawable.bg_banner_warn else R.drawable.bg_card)
            setPadding(dp(12), dp(10), dp(12), dp(12))
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(8)
        card.layoutParams = lp

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(
            label(step.number.toString() + "단계 · " + step.title, 13, if (isCurrent) R.color.accent else R.color.text, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        head.addView(label(PermissionOnboarding.statusLabel(on), 11, if (on) R.color.good else R.color.muted, true))
        card.addView(head)

        card.addView(label(step.reason, 11, R.color.muted, false).apply { setPadding(0, dp(4), 0, 0) })

        if (!on) {
            for (line in step.howTo) {
                card.addView(label("→ " + line, 11, R.color.text, false).apply { setPadding(0, dp(3), 0, 0) })
            }
            step.note?.let {
                card.addView(label(it, 10, R.color.warn, false).apply { setPadding(0, dp(5), 0, 0) })
            }
            val button = label(step.button, 12, R.color.accent, true).apply {
                background = getDrawable(R.drawable.bg_chip_on)
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(9), dp(12), dp(9))
                isClickable = true
                setOnClickListener { openPermissionStep(step) }
            }
            val blp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            blp.topMargin = dp(9)
            card.addView(button, blp)
        }
        return card
    }

    /**
     * 앱을 열 때·배너를 눌렀을 때 뜨는 권한 안내 다이얼로그.
     * 주 버튼은 지금 꺼진 첫 번째 권한을 바로 요청·설정으로 열고, 보조 버튼은 '나중에'다.
     */
    private fun showPermissionDialog(force: Boolean = false) {
        if (isFinishing) return
        val granted = PermissionOnboarding.granted(this)
        val step = PermissionOnboarding.current(granted)
        if (step == null) {
            dismissPermissionDialog()
            return
        }
        if (!force && Prefs.permissionDialogSnoozed(this)) return
        dismissPermissionDialog()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), 0)
        }
        box.addView(
            label(
                "아래 네 가지를 켜면 바로 시작됩니다. (" + PermissionOnboarding.progressLabel(granted) + ")",
                11, R.color.muted, false
            )
        )
        for (s in PermissionOnboarding.steps) {
            val on = granted[s.key] == true
            val isCurrent = s == step
            box.addView(
                label(
                    s.number.toString() + ". " + s.title + "   " + PermissionOnboarding.statusLabel(on),
                    12, if (on) R.color.good else R.color.text, isCurrent
                ).apply { setPadding(0, dp(8), 0, 0) }
            )
            if (!isCurrent) continue
            box.addView(label(s.reason, 11, R.color.muted, false).apply { setPadding(0, dp(2), 0, 0) })
            for (line in s.howTo) {
                box.addView(label("→ " + line, 11, R.color.accent, false).apply { setPadding(0, dp(2), 0, 0) })
            }
            s.note?.let {
                box.addView(label(it, 10, R.color.warn, false).apply { setPadding(0, dp(4), 0, 0) })
            }
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(PermissionOnboarding.DIALOG_TITLE)
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(step.button) { _, _ ->
                Prefs.clearPermissionDialogSnooze(this)
                openPermissionStep(step)
            }
            .setNegativeButton(PermissionOnboarding.LATER) { _, _ ->
                Prefs.snoozePermissionDialog(this)
            }
            .create()
        dialog.setOnDismissListener { permissionDialog = null }
        permissionDialog = dialog
        dialog.show()
    }

    private fun dismissPermissionDialog() {
        val dialog = permissionDialog
        permissionDialog = null
        try {
            dialog?.dismiss()
        } catch (_: Exception) {
        }
    }

    /** 꺼진 첫 권한을 바로 연다 — 위치·알림은 시스템 팝업, 접근성·다른 앱 위에 표시는 설정 화면. */
    private fun openPermissionStep(step: PermissionOnboarding.Step) {
        continuingPermissions = true
        dismissPermissionDialog()
        when (step.key) {
            PermissionOnboarding.Key.LOCATION -> AppPermissions.requestLocation(this)
            PermissionOnboarding.Key.NOTIFICATION -> AppPermissions.requestNotification(this)
            PermissionOnboarding.Key.ACCESSIBILITY -> AppPermissions.openAccessibility(this)
            PermissionOnboarding.Key.OVERLAY -> AppPermissions.openOverlay(this)
        }
    }

    private fun label(value: String, sizeSp: Int, colorRes: Int, bold: Boolean): TextView =
        TextView(this).apply {
            text = value
            textSize = sizeSp.toFloat()
            setTextColor(getColor(colorRes))
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setLineSpacing(0f, 1.1f)
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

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

        // 첫 화면의 '플로팅 바' 버튼이 진짜 화면 위 바를 켜고 끄도록 잇는다.
        try {
            web.addJavascriptInterface(FloatingBarToggle(this), FloatingBarToggle.NAME)
        } catch (_: Exception) {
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
                wireFloatToggle()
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

        // 권한이 다 켜지기 전에는 레이더(지도)를 띄우지 않는다 — 가람막이 먼저다.
        if (PermissionOnboarding.allGranted(PermissionOnboarding.granted(this))) {
            loadMap()
        } else {
            tvMapLoading.visibility = View.GONE
        }
    }

    private fun loadMap() {
        val base = Prefs.serverUrl(this).trim().trimEnd('/')
        if (base.isEmpty()) {
            showMapError("레이더 서버 주소가 설정되지 않았습니다")
            return
        }
        mapLoadRequested = true
        pageReady = false
        mapFailed = false
        mapError.visibility = View.GONE
        tvMapLoading.visibility = View.VISIBLE
        handler.removeCallbacks(mapTimeout)
        handler.postDelayed(mapTimeout, MAP_TIMEOUT_MS)

        // 앱이 이미 알고 있는 좌표를 붙여 연다(캐시 좌표라도 없으면 지도는 기본 강남 중심으로 뜬다).
        val loc = ZoneLocator.lastLocation(this)
        // 켜 둔 앱·기사 등급(프로·법인)도 함께 넘겨, 웹이 같은 모수로 순번을 계산하게 한다.
        web.loadUrl(
            DashboardUrl.build(
                base,
                loc?.first,
                loc?.second,
                Prefs.distLimitMeters(this),
                Prefs.driverPro(this),
                Prefs.driverCorp(this),
            )
        )
    }

    private fun showMapError(message: String) {
        mapFailed = true
        pageReady = false
        tvMapLoading.visibility = View.GONE
        tvMapError.text = message
        mapError.visibility = View.VISIBLE
    }

    // ------------------------------------------------- 구역 분석 (4번째 탭)

    private var analysisWeb: WebView? = null
    private var analysisLoaded = false
    private var analysisPageReady = false
    private var analysisPushedLat = Double.NaN
    private var analysisPushedLng = Double.NaN

    /**
     * 📊 구역 분석 — 8082 의 `?view=analysis` 화면을 앱 안에서 연다.
     *
     * 지도 위 구역 원·시간대별 표·날짜 고르기는 모두 웹이 그린다(웹·미니앱과 같은 화면).
     * 앱은 내 좌표만 넘겨 주고, 처음 열 때 한 번 불러온 뒤에는 탭을 다시 눌러도 그대로 둔다.
     */
    private fun loadAnalysisMap() {
        val w = analysisWeb ?: setupAnalysisWeb()
        if (analysisLoaded) {
            pushAnalysisLocation(force = true)
            return
        }
        val base = Prefs.serverUrl(this).trim().trimEnd('/')
        if (base.isEmpty()) {
            showAnalysisError("구역 분석 서버 주소가 설정되지 않았습니다")
            return
        }
        analysisLoaded = true
        analysisPageReady = false
        analysisError.visibility = View.GONE
        tvAnalysisLoading.visibility = View.VISIBLE
        val loc = ZoneLocator.lastLocation(this)
        w.loadUrl(DashboardUrl.buildAnalysis(base, loc?.first, loc?.second))
    }

    private fun setupAnalysisWeb(): WebView {
        val w = findViewById<WebView>(R.id.analysisWeb)
        analysisWeb = w
        w.setBackgroundColor(0xFF0B0F17.toInt())
        val s = w.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.cacheMode = WebSettings.LOAD_DEFAULT
        s.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        s.setGeolocationEnabled(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            s.safeBrowsingEnabled = true
        }
        // 서버에 못 닿을 때 기기 기록(최근 30일)으로 `🏠 귀가 콜 찾기`를 그리는 다리 (v1.0.35).
        w.addJavascriptInterface(HomeboundBridge(this), HomeboundBridge.NAME)
        w.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                callback?.invoke(origin, true, false)
            }
        }
        w.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                analysisPageReady = true
                tvAnalysisLoading.visibility = View.GONE
                analysisError.visibility = View.GONE
                pushAnalysisLocation(force = true)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request == null || request.isForMainFrame) {
                    showAnalysisError("네트워크 연결을 확인하고 다시 시도해 주세요")
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: android.webkit.WebResourceResponse?
            ) {
                if (request == null || request.isForMainFrame) {
                    showAnalysisError("구역 분석 서버가 응답하지 않아요 (HTTP " + (errorResponse?.statusCode ?: 0) + ")")
                }
            }
        }
        return w
    }

    private fun showAnalysisError(message: String) {
        analysisPageReady = false
        tvAnalysisLoading.visibility = View.GONE
        tvAnalysisError.text = message
        analysisError.visibility = View.VISIBLE
    }

    private fun pushAnalysisLocation(force: Boolean) {
        if (!analysisPageReady) return
        val loc = ZoneLocator.lastLocation(this) ?: return
        if (!force && !analysisPushedLat.isNaN() && !analysisPushedLng.isNaN()) {
            val moved = Math.abs(loc.first - analysisPushedLat) + Math.abs(loc.second - analysisPushedLng)
            if (moved < 0.00005) return
        }
        analysisPushedLat = loc.first
        analysisPushedLng = loc.second
        val js = "window.aicallSetMyLocation&&window.aicallSetMyLocation(" + loc.first + "," + loc.second + ");"
        try {
            analysisWeb?.evaluateJavascript(js, null)
        } catch (_: Exception) {
        }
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

    /** 페이지의 `플로팅 바` 버튼을 화면 위 바에 잇는다(페이지를 다시 열 때마다 한 번). */
    private fun wireFloatToggle() {
        try {
            web.evaluateJavascript(FloatingBarToggle.WIRE_JS, null)
        } catch (_: Exception) {
        }
    }

    /** 페이지에 넘길 HUD 스크립트 — 앱 목록·반경·감춰야 할 다른 앱 이름을 설정값으로 채운다. */
    private fun radarHudJs(): String {
        val apps = DashboardUrl.appsJson(Prefs.enabledApps(this))
        val radius = Prefs.distLimitMeters(this)
        val tierPro = Prefs.driverPro(this)
        val tierCorp = Prefs.driverCorp(this)
        val offLabels = CallApp.values()
            .filter { !Prefs.isAppEnabled(this, it.id) }
            .joinToString(",") { "'" + it.label + "'" }
        return """
(function(){
  try {
    var apps = $apps;
    var radius = $radius;
    var tierPro = $tierPro;
    var tierCorp = $tierCorp;
    if (!document.getElementById('aicallHudStyle')) {
      var st = document.createElement('style');
      st.id = 'aicallHudStyle';
      st.textContent = 'header,.tabs,.app-bar{display:none!important}.wrap{padding-top:6px!important}';
      document.head.appendChild(st);
    }
    try { localStorage.setItem('aicall_apps', JSON.stringify(apps)); } catch (e) {}
    try { if (typeof selectedApps !== 'undefined') { selectedApps = apps; } } catch (e) {}
    try { if (typeof setRadius === 'function') { setRadius(radius); } } catch (e) {}
    // 설정에서 기사 등급을 바꿔 돌아오면 웹의 순번 모수도 그 자리에서 바꾼다.
    try { if (typeof window.aicallSetDriverTier === 'function') { window.aicallSetDriverTier(tierPro, tierCorp); } } catch (e) {}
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

    companion object {
        private const val TICK_MS = 4000L
        private const val MAP_TIMEOUT_MS = 12_000L

        /** 알림에서 넘어올 때 무엇을 열지 — 운행일지의 복귀 교통편 카드. */
        const val EXTRA_OPEN = "open"
        const val OPEN_RETURN = "return"
    }
}
