package com.aicallradar.app

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.CallLogStore
import com.aicallradar.app.data.CallRecord
import com.aicallradar.app.data.CallType
import com.aicallradar.app.data.CallTypeSpans
import com.aicallradar.app.data.PingClient
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.TrialManager
import com.aicallradar.app.data.ZoneCatalog
import com.aicallradar.app.data.ZoneLocator
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var stA11y: TextView
    private lateinit var btnA11y: TextView
    private lateinit var stLoc: TextView
    private lateinit var btnLoc: TextView
    private lateinit var stOverlay: TextView
    private lateinit var btnOverlay: TextView
    private lateinit var stNoti: TextView
    private lateinit var btnNoti: TextView

    private lateinit var tvZoneName: TextView
    private lateinit var tvZoneDesc: TextView
    private lateinit var tvToday: TextView
    private lateinit var tvRankNum: TextView
    private lateinit var tvStatsApp: TextView
    private lateinit var tvStatsType: TextView

    private lateinit var appChips: LinearLayout
    private lateinit var typeChips: FlowLayout
    private lateinit var zoneList: LinearLayout
    private lateinit var callList: LinearLayout
    private lateinit var tvEmpty: TextView

    private lateinit var swFloat: Switch
    private lateinit var etServer: EditText
    private lateinit var btnSaveServer: TextView
    private lateinit var etPackages: EditText
    private lateinit var btnSavePackages: TextView
    private lateinit var tvDeviceId: TextView
    private lateinit var tvPingStatus: TextView
    private lateinit var btnWeb: TextView

    private lateinit var tvTier: TextView
    private lateinit var tvTierLine: TextView
    private lateinit var tvTierDesc: TextView
    private lateinit var etVip: EditText
    private lateinit var btnVip: TextView

    private lateinit var tabRadar: TextView
    private lateinit var tabLog: TextView
    private lateinit var pageRadar: LinearLayout
    private lateinit var pageLog: LinearLayout
    private lateinit var logbook: LogbookPanel
    private var logTabSelected = false

    private val handler = Handler(Looper.getMainLooper())
    private val wonFmt = NumberFormat.getNumberInstance(Locale.KOREA)
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.KOREA)

    private val tick = object : Runnable {
        override fun run() {
            if (logTabSelected) {
                logbook.refreshAll()
            } else {
                renderChecklist()
                renderTier()
                renderStats()
            }
            tvPingStatus.text = "서버 전송: " + PingClient.lastStatus
            handler.postDelayed(this, 4000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        Notifier.ensureChannels(this)
        Prefs.ensureDeviceId(this)

        bindViews()
        setupChecklist()
        setupSettings()
        setupTier()
        setupTabs()

        renderChips()
        renderChecklist()
        renderTier()
        renderStats()

        // 위치가 새로 들어오면 스팟 거리·내 구역을 바로 다시 그린다.
        val watcher: () -> Unit = {
            renderChecklist()
            renderStats()
        }
        locationWatcher = watcher
        ZoneLocator.addWatcher(watcher)
    }

    private var locationWatcher: (() -> Unit)? = null

    override fun onResume() {
        super.onResume()
        // 화면을 보는 동안 GPS·NETWORK 로 최신 좌표를 주기적으로 받는다(8초 간격).
        ZoneLocator.startVisible(this)
        renderChips()
        renderChecklist()
        renderTier()
        renderStats()
        logbook.refreshAll(force = true)
        handler.removeCallbacks(tick)
        handler.post(tick)
        // 앱을 보고 있는 동안에도 내 주변 콜 알림이 돌게 한다(PRO · 알림 켜짐일 때만).
        if (Prefs.pushEnabled(this)) NearbyPoller.ensureStarted(this)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        ZoneLocator.stopVisible()
        super.onPause()
    }

    override fun onDestroy() {
        locationWatcher?.let { ZoneLocator.removeWatcher(it) }
        locationWatcher = null
        super.onDestroy()
    }

    // ---------------------------------------------------------------- bind

    private fun bindViews() {
        stA11y = findViewById(R.id.stA11y)
        btnA11y = findViewById(R.id.btnA11y)
        stLoc = findViewById(R.id.stLoc)
        btnLoc = findViewById(R.id.btnLoc)
        stOverlay = findViewById(R.id.stOverlay)
        btnOverlay = findViewById(R.id.btnOverlay)
        stNoti = findViewById(R.id.stNoti)
        btnNoti = findViewById(R.id.btnNoti)

        tvZoneName = findViewById(R.id.tvZoneName)
        tvZoneDesc = findViewById(R.id.tvZoneDesc)
        tvToday = findViewById(R.id.tvToday)
        tvRankNum = findViewById(R.id.tvRankNum)
        tvStatsApp = findViewById(R.id.tvStatsApp)
        tvStatsType = findViewById(R.id.tvStatsType)

        appChips = findViewById(R.id.appChips)
        typeChips = findViewById(R.id.typeChips)
        typeChips.rowGap = dp(6)
        zoneList = findViewById(R.id.zoneList)
        callList = findViewById(R.id.callList)
        tvEmpty = findViewById(R.id.tvEmpty)

        swFloat = findViewById(R.id.swFloat)
        etServer = findViewById(R.id.etServer)
        btnSaveServer = findViewById(R.id.btnSaveServer)
        etPackages = findViewById(R.id.etPackages)
        btnSavePackages = findViewById(R.id.btnSavePackages)
        tvDeviceId = findViewById(R.id.tvDeviceId)
        tvPingStatus = findViewById(R.id.tvPingStatus)
        btnWeb = findViewById(R.id.btnWeb)

        tvTier = findViewById(R.id.tvTier)
        tvTierLine = findViewById(R.id.tvTierLine)
        tvTierDesc = findViewById(R.id.tvTierDesc)
        etVip = findViewById(R.id.etVip)
        btnVip = findViewById(R.id.btnVip)

        tabRadar = findViewById(R.id.tabRadar)
        tabLog = findViewById(R.id.tabLog)
        pageRadar = findViewById(R.id.pageRadar)
        pageLog = findViewById(R.id.pageLog)
    }

    // ----------------------------------------------------------- tabs

    private fun setupTabs() {
        logbook = LogbookPanel(this)
        logbook.setup()
        tabRadar.setOnClickListener { selectTab(log = false) }
        tabLog.setOnClickListener { selectTab(log = true) }
        selectTab(log = false)
    }

    private fun selectTab(log: Boolean) {
        logTabSelected = log
        pageRadar.visibility = if (log) View.GONE else View.VISIBLE
        pageLog.visibility = if (log) View.VISIBLE else View.GONE
        styleTab(tabRadar, !log)
        styleTab(tabLog, log)
        if (log) {
            logbook.refreshAll(force = true)
        } else {
            renderChecklist()
            renderStats()
        }
    }

    private fun styleTab(tab: TextView, on: Boolean) {
        tab.setTextColor(getColor(if (on) R.color.accent else R.color.muted))
        tab.background = getDrawable(if (on) R.drawable.bg_chip_on else R.drawable.bg_card)
    }

    // ---------------------------------------------------------- checklist

    private fun setupChecklist() {
        btnA11y.setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (e: Exception) {
                toast("접근성 설정을 열 수 없습니다")
            }
        }
        btnLoc.setOnClickListener {
            requestPermissions(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ),
                REQ_LOCATION
            )
        }
        btnOverlay.setOnClickListener { openOverlaySettings() }
        btnNoti.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATION)
            } else {
                openNotificationSettings()
            }
        }
    }

    private fun openOverlaySettings() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + packageName)
                )
            )
        } catch (e: Exception) {
            toast("설정 화면을 열 수 없습니다")
        }
    }

    private fun openNotificationSettings() {
        try {
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            )
        } catch (e: Exception) {
            toast("알림 설정을 열 수 없습니다")
        }
    }

    private fun isAccessibilityOn(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.contains(packageName) && enabled.contains("CallAccessibilityService")
    }

    private fun hasLocation(): Boolean =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun hasOverlay(): Boolean = Settings.canDrawOverlays(this)

    private fun hasNotification(): Boolean {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        return nm.areNotificationsEnabled()
    }

    private fun renderChecklist() {
        setStatus(stA11y, isAccessibilityOn(), "켜짐", "꺼짐")
        setStatus(stLoc, hasLocation(), "허용", "꺼짐")
        setStatus(stOverlay, hasOverlay(), "허용", "꺼짐")
        setStatus(stNoti, hasNotification(), "허용", "꺼짐")
    }

    private fun setStatus(view: TextView, on: Boolean, onText: String, offText: String) {
        view.text = if (on) onText else offText
        view.setTextColor(getColor(if (on) R.color.good else R.color.hot))
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOCATION) {
            // 방금 허용했으면 그 자리에서 최신 좌표를 요청한다.
            ZoneLocator.startVisible(this)
        }
        renderChecklist()
        renderStats()
    }

    // -------------------------------------------------------------- chips

    private fun renderChips() {
        val apps = Prefs.enabledApps(this)
        appChips.removeAllViews()
        for (app in CallApp.values()) {
            val chip = makeChip(app.label, apps.contains(app.id))
            chip.setOnClickListener {
                val current = HashSet(Prefs.enabledApps(this))
                if (current.contains(app.id)) {
                    if (current.size <= 1) {
                        toast("콜 앱은 최소 1개는 켜 두어야 합니다")
                        return@setOnClickListener
                    }
                    current.remove(app.id)
                } else {
                    current.add(app.id)
                }
                Prefs.setEnabledApps(this, current)
                renderChips()
                renderStats()
            }
            appChips.addView(chip, chipParams())
        }

        val types = Prefs.kakaoTypes(this)
        typeChips.removeAllViews()
        for (type in CallType.order) {
            val chip = makeChip(type.label, types.contains(type.id))
            chip.setOnClickListener {
                val current = HashSet(Prefs.kakaoTypes(this))
                if (current.contains(type.id)) {
                    if (current.size <= 1) {
                        toast("콜 종류는 최소 1개는 켜 두어야 합니다")
                        return@setOnClickListener
                    }
                    current.remove(type.id)
                } else {
                    current.add(type.id)
                }
                Prefs.setKakaoTypes(this, current)
                renderChips()
                renderStats()
            }
            typeChips.addView(chip, chipParams())
        }
    }

    private fun makeChip(label: String, on: Boolean): TextView {
        val chip = TextView(this)
        chip.text = label
        chip.textSize = 12f
        chip.gravity = Gravity.CENTER
        chip.setPadding(dp(12), dp(7), dp(12), dp(7))
        chip.setTextColor(getColor(if (on) R.color.accent else R.color.muted))
        chip.background = getDrawable(if (on) R.drawable.bg_chip_on else R.drawable.bg_chip_off)
        chip.isClickable = true
        return chip
    }

    private fun chipParams(): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        p.marginEnd = dp(6)
        return p
    }

    // -------------------------------------------------------------- stats

    private fun isVisible(r: CallRecord): Boolean {
        if (!Prefs.enabledApps(this).contains(r.app)) return false
        if (r.app == CallApp.KAKAO.id && !Prefs.kakaoTypes(this).contains(r.type)) return false
        return true
    }

    private fun renderStats() {
        val now = System.currentTimeMillis()
        val todayStart = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val all = CallLogStore.recent(this, 600)
        val today = all.filter { it.receivedAt >= todayStart && isVisible(it) }
        val last15 = today.count { now - it.receivedAt <= 15L * 60L * 1000L }
        val last30 = today.filter { now - it.receivedAt <= 30L * 60L * 1000L }
        val avg = if (today.isEmpty()) 0 else today.sumOf { it.netFare } / today.size

        tvToday.text = "오늘 수신 콜 " + today.size + "건 · 평균 실수령 " + won(avg)
        tvRankNum.text = last15.toString() + "건"

        val byApp = StringBuilder("앱별")
        for (app in CallApp.values()) {
            val count = today.count { it.app == app.id }
            byApp.append(" · ").append(app.label).append(" ").append(count)
        }
        tvStatsApp.text = byApp.toString()

        val byType = StringBuilder("카카오T 종류")
        for (type in CallType.order) {
            val label = when (type) {
                CallType.PARTNER -> "제휴"
                CallType.LOW -> "저단가"
                CallType.NORMAL -> "일반"
                CallType.REC -> "추천가"
                CallType.VIP -> "프리미엄"
                CallType.HOME -> "귀가"
            }
            val count = today.count { it.type == type.id }
            byType.append(" · ").append(label).append(" ").append(count)
        }
        tvStatsType.text = byType.toString()

        renderZoneHero(last30, last15)
        renderZoneList(last30)
        renderCalls(all.filter { isVisible(it) })
    }

    private fun renderZoneHero(last30: List<CallRecord>, last15: Int) {
        val loc = ZoneLocator.lastLocation(this)
        val nearest = loc?.let { ZoneCatalog.nearest(it.first, it.second) }
        val zone = nearest?.takeIf { it.second <= 3000.0 }?.first
        if (zone != null && loc != null) {
            val distance = ZoneCatalog.distanceMeters(loc.first, loc.second, zone)
            val count = last30.count { it.zoneId == zone.id }
            tvZoneName.text = zone.name
            tvZoneDesc.text = fmtDistance(distance) + " · 최근 15분 " + last15 + "건 · 30분 " + count + "건" + freshnessSuffix()
        } else if (nearest != null) {
            tvZoneName.text = "강남 스팟 밖"
            tvZoneDesc.text = "가장 가까운 " + nearest.first.name + " " + fmtDistance(nearest.second) +
                " · 최근 15분 " + last15 + "건" + freshnessSuffix()
        } else {
            tvZoneName.text = "위치 확인 중"
            tvZoneDesc.text = when {
                !hasLocation() -> "위치 권한을 허용하면 내 스팟이 표시됩니다"
                !ZoneLocator.isLocationEnabled(this) -> "휴대폰 위치(GPS)가 꺼져 있습니다. 설정 → 위치에서 켜 주세요"
                ZoneLocator.lastFixAt() > 0L -> "좌표를 받았지만 스팟 계산 전입니다. 잠시 후 다시 확인하세요"
                else -> "GPS 좌표를 요청하는 중입니다. 5~10초만 기다려 주세요"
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

    private fun renderZoneList(last30: List<CallRecord>) {
        zoneList.removeAllViews()
        val loc = ZoneLocator.lastLocation(this)
        val inflater = LayoutInflater.from(this)
        val ordered = if (loc != null) {
            ZoneCatalog.zones
                .map { it to ZoneCatalog.distanceMeters(loc.first, loc.second, it) }
                .sortedBy { it.second }
        } else {
            ZoneCatalog.zones.map { it to -1.0 }
        }
        for ((zone, distance) in ordered.take(4)) {
            val row = inflater.inflate(R.layout.item_zone, zoneList, false)
            row.findViewById<TextView>(R.id.zoneName).text = zone.name
            val count = last30.count { it.zoneId == zone.id }
            row.findViewById<TextView>(R.id.zoneDesc).text =
                if (distance >= 0) fmtDistance(distance) + " · 30분 콜 " + count + "건"
                else "위치 권한 필요"
            val calls = row.findViewById<TextView>(R.id.zoneCalls)
            calls.text = count.toString() + "건"
            calls.setTextColor(getColor(if (count > 0) R.color.hot else R.color.muted))
            zoneList.addView(row)
        }
    }

    private fun renderCalls(records: List<CallRecord>) {
        callList.removeAllViews()
        val recent = records.take(8)
        tvEmpty.visibility = if (recent.isEmpty()) View.VISIBLE else View.GONE
        val inflater = LayoutInflater.from(this)
        for (r in recent) {
            val row = inflater.inflate(R.layout.item_call, callList, false)
            val typeView = row.findViewById<TextView>(R.id.itemType)
            typeView.text = CallTypeSpans.inAppLabel(r.type, r.typeLabel())
            row.findViewById<TextView>(R.id.itemRoute).text =
                (if (r.origin.isEmpty()) "출발지 ?" else r.origin) + " → " +
                    (if (r.destination.isEmpty()) "도착지 ?" else r.destination)
            var meta = timeFmt.format(Date(r.receivedAt)) + " · " + r.appLabel()
            if (r.isCash) meta += " · 현금 -20%"
            if (r.badges.isNotEmpty()) meta += " · " + r.badges.joinToString(" ")
            row.findViewById<TextView>(R.id.itemMeta).text = meta
            row.findViewById<TextView>(R.id.itemFare).text = won(r.netFare)
            callList.addView(row)
        }
    }

    // ------------------------------------------------------------ settings

    private fun setupSettings() {
        etServer.setText(Prefs.serverUrl(this))
        etPackages.setText(Prefs.packagesRaw(this))
        tvDeviceId.text = "익명 기기 ID: " + Prefs.ensureDeviceId(this)
        tvPingStatus.text = "서버 전송: " + PingClient.lastStatus

        btnSaveServer.setOnClickListener {
            val value = etServer.text.toString().trim()
            Prefs.setServerUrl(this, value)
            toast(if (value.isEmpty()) "서버 주소를 비웠습니다 (로컬 저장만)" else "서버 주소를 저장했습니다")
        }

        btnSavePackages.setOnClickListener {
            val value = etPackages.text.toString().trim()
            val normalized = if (value.isEmpty()) Prefs.DEFAULT_PACKAGES else value
            Prefs.setPackagesRaw(this, normalized)
            etPackages.setText(normalized)
            toast("감시할 앱 패키지를 저장했습니다")
        }

        swFloat.isChecked = Prefs.floatEnabled(this) && hasOverlay() && TrialManager.isPro(this)
        swFloat.setOnCheckedChangeListener { _, checked ->
            if (checked && !TrialManager.isPro(this)) {
                swFloat.isChecked = false
                toast("플로팅 바는 PRO 기능입니다. 무료 체험 중이거나 지인 코드를 등록하면 쓸 수 있어요")
                return@setOnCheckedChangeListener
            }
            if (checked && !hasOverlay()) {
                swFloat.isChecked = false
                toast("'다른 앱 위에 표시' 권한을 먼저 허용해 주세요")
                openOverlaySettings()
                return@setOnCheckedChangeListener
            }
            Prefs.setFloatEnabled(this, checked)
            if (checked) {
                FloatingBarService.start(this)
            } else {
                FloatingBarService.stop(this)
            }
        }

        btnWeb.setOnClickListener {
            val base = Prefs.serverUrl(this).trim()
            if (base.isEmpty()) {
                toast("공유 서버 주소를 먼저 입력하세요")
                return@setOnClickListener
            }
            startActivity(Intent(this, WebDashboardActivity::class.java))
        }
    }

    // ---------------------------------------------------------------- PRO

    private fun setupTier() {
        renderTier()
        btnVip.setOnClickListener {
            val code = etVip.text.toString().trim()
            if (code.isEmpty()) {
                toast("코드를 입력해 주세요")
                return@setOnClickListener
            }
            btnVip.isEnabled = false
            btnVip.text = "확인 중…"
            TrialManager.redeemAsync(this, code) { result ->
                btnVip.isEnabled = true
                btnVip.text = "코드 등록"
                when (result) {
                    is TrialManager.RedeemResult.Ok -> {
                        etVip.setText("")
                        toast(
                            if (result.verifiedByServer) "PRO 지인 무료가 열렸습니다"
                            else "PRO 지인 무료로 열렸습니다 (서버 미연결 · 기기에만 등록)"
                        )
                        renderTier()
                        renderStats()
                    }

                    is TrialManager.RedeemResult.Failed -> toast(result.message)
                }
            }
        }
    }

    private fun renderTier() {
        val status = TrialManager.status(this)
        tvTier.text = status.badge
        tvTierLine.text = status.title
        tvTierDesc.text = status.detail
        val colorRes = when (status.tier) {
            TrialManager.Tier.VIP -> R.color.accent
            TrialManager.Tier.TRIAL -> R.color.good
            TrialManager.Tier.BASIC -> R.color.muted
        }
        tvTier.setTextColor(getColor(colorRes))
        tvTierLine.setTextColor(getColor(colorRes))
        tvTier.background = getDrawable(if (status.isPro) R.drawable.bg_pill_good else R.drawable.bg_chip_off)
    }

    // ------------------------------------------------------------- helpers

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun won(value: Int): String = wonFmt.format(value) + "원"

    private fun fmtDistance(meters: Double): String =
        if (meters < 1000) meters.toInt().toString() + "m"
        else String.format(Locale.KOREA, "%.1fkm", meters / 1000)

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val REQ_LOCATION = 10
        private const val REQ_NOTIFICATION = 11
    }
}
