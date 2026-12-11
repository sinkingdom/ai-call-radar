package com.aicallradar.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.ReturnCatalog
import com.aicallradar.app.data.TrialManager
import kotlin.math.roundToInt

/**
 * ⚙️ 설정 — 기사님이 실제로 켜고 끄는 것만 둔다.
 *  - 필수 권한 4종(접근성·위치·다른 앱 위에 표시·알림)
 *  - 탐색 반경(500m / 1km) · 감시 앱(카카오T·티맵·로지·콜마너) 켜기/끄기
 *  - PRO 코드 입력·적용 상태
 *
 * 공유 서버 주소·감시할 기사 앱 패키지·익명 기기 ID 는 화면에 두지 않는다.
 * 앱이 기본값([Prefs.DEFAULT_SERVER], [Prefs.DEFAULT_PACKAGES])과 자동 생성 ID 로만 동작한다.
 */
class SettingsActivity : Activity() {

    private lateinit var stA11y: TextView
    private lateinit var btnA11y: TextView
    private lateinit var stLoc: TextView
    private lateinit var btnLoc: TextView
    private lateinit var stOverlay: TextView
    private lateinit var btnOverlay: TextView
    private lateinit var stNoti: TextView
    private lateinit var btnNoti: TextView

    private lateinit var chipRadius500: TextView
    private lateinit var chipRadius1000: TextView
    private lateinit var swCallAlerts: Switch
    private lateinit var swAppKakao: Switch
    private lateinit var swAppTmap: Switch
    private lateinit var swAppLogi: Switch
    private lateinit var swAppColma: Switch
    private lateinit var swDriverPro: Switch
    private lateinit var swDriverCorp: Switch

    private lateinit var tvTierBadge: TextView
    private lateinit var tvTierLine: TextView
    private lateinit var tvTierDesc: TextView
    private lateinit var etVip: EditText
    private lateinit var btnVip: TextView

    private var bindingApps = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        bindViews()

        findViewById<TextView>(R.id.btnBack).setOnClickListener { finish() }
        setupChecklist()
        setupRadar()
        setupTier()
        setupReturnSpots()
        setupLegal()
        setupVersion()
    }

    override fun onResume() {
        super.onResume()
        renderChecklist()
        renderRadar()
        renderTier()
        renderReturnSpots()
    }

    private fun bindViews() {
        stA11y = findViewById(R.id.stA11y)
        btnA11y = findViewById(R.id.btnA11y)
        stLoc = findViewById(R.id.stLoc)
        btnLoc = findViewById(R.id.btnLoc)
        stOverlay = findViewById(R.id.stOverlay)
        btnOverlay = findViewById(R.id.btnOverlay)
        stNoti = findViewById(R.id.stNoti)
        btnNoti = findViewById(R.id.btnNoti)

        chipRadius500 = findViewById(R.id.chipRadius500)
        chipRadius1000 = findViewById(R.id.chipRadius1000)
        swCallAlerts = findViewById(R.id.swCallAlerts)
        swAppKakao = findViewById(R.id.swAppKakao)
        swAppTmap = findViewById(R.id.swAppTmap)
        swAppLogi = findViewById(R.id.swAppLogi)
        swAppColma = findViewById(R.id.swAppColma)
        swDriverPro = findViewById(R.id.swDriverPro)
        swDriverCorp = findViewById(R.id.swDriverCorp)

        tvTierBadge = findViewById(R.id.tvTierBadge)
        tvTierLine = findViewById(R.id.tvTierLine)
        tvTierDesc = findViewById(R.id.tvTierDesc)
        etVip = findViewById(R.id.etVip)
        btnVip = findViewById(R.id.btnVip)
    }

    // ------------------------------------------------------------- permissions

    private fun setupChecklist() {
        btnA11y.setOnClickListener { AppPermissions.openAccessibility(this) }
        btnLoc.setOnClickListener { AppPermissions.requestLocation(this) }
        btnOverlay.setOnClickListener { AppPermissions.openOverlay(this) }
        btnNoti.setOnClickListener { AppPermissions.requestNotification(this) }
    }

    private fun renderChecklist() {
        setStatus(stA11y, AppPermissions.accessibility(this), "켜짐", "꺼짐")
        setStatus(stLoc, AppPermissions.location(this), "허용", "꺼짐")
        setStatus(stOverlay, AppPermissions.overlay(this), "허용", "꺼짐")
        setStatus(stNoti, AppPermissions.notification(this), "허용", "꺼짐")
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
        if (requestCode == AppPermissions.REQ_LOCATION) {
            // 방금 허용했으면 그 자리에서 최신 좌표를 요청한다.
            com.aicallradar.app.data.ZoneLocator.startVisible(this)
        }
        renderChecklist()
    }

    // ----------------------------------------------------- radar radius & apps

    /**
     * 탐색 반경(500m / 1km)과 감시 앱 4개 — 기사님이 직접 바꾸는 두 가지만 둔다.
     * 콜 등급 필터는 넣지 않는다("다 들어와도 상관없다").
     */
    private fun setupRadar() {
        chipRadius500.setOnClickListener { selectRadius(Prefs.RADII[0]) }
        chipRadius1000.setOnClickListener { selectRadius(Prefs.RADII[1]) }
        // 상단 콜 알림(근처·내 콜 팝업) — 첫 화면의 같은 버튼과 Prefs 하나를 같이 본다(v1.0.20).
        swCallAlerts.setOnCheckedChangeListener { _, checked ->
            if (bindingApps) return@setOnCheckedChangeListener
            Prefs.setCallAlertsEnabled(this, checked)
            if (!checked) Notifier.clearCallAlerts(this)
            toast(if (checked) "상단 콜 알림을 켰습니다" else "상단 콜 알림을 껐습니다 · 수신 콜은 그대로 쌓입니다")
        }
        // 기사 등급 — 받을 수 있는 콜만으로 순번을 세게 한다(v1.0.21).
        swDriverPro.setOnCheckedChangeListener { _, checked ->
            if (bindingApps) return@setOnCheckedChangeListener
            Prefs.setDriverPro(this, checked)
            toast(if (checked) "카카오T 프로 기사 · 프리미엄 콜까지 순번에 넣습니다" else "일반 기사 기준 · 프리미엄 콜은 순번에서 뺍니다")
        }
        swDriverCorp.setOnCheckedChangeListener { _, checked ->
            if (bindingApps) return@setOnCheckedChangeListener
            Prefs.setDriverCorp(this, checked)
            toast(if (checked) "법인 기사 · 법인 콜까지 순번에 넣습니다" else "일반 기사 기준 · 법인 콜은 순번에서 뺍니다")
        }
        bindAppSwitch(swAppKakao, CallApp.KAKAO)
        bindAppSwitch(swAppTmap, CallApp.TMAP)
        bindAppSwitch(swAppLogi, CallApp.LOGI)
        bindAppSwitch(swAppColma, CallApp.COLMA)
    }

    private fun selectRadius(meters: Int) {
        if (Prefs.distLimitMeters(this) == meters) return
        Prefs.setDistLimitMeters(this, meters)
        renderRadar()
        toast("탐색 반경을 " + Prefs.radiusLabel(meters) + "로 바꿨습니다")
    }

    private fun bindAppSwitch(sw: Switch, app: CallApp) {
        sw.setOnCheckedChangeListener { _, checked ->
            if (bindingApps) return@setOnCheckedChangeListener
            if (!Prefs.setAppEnabled(this, app.id, checked)) {
                // 마지막 한 개는 끄지 않는다 — 다 끄면 알림이 하나도 오지 않는다.
                bindingApps = true
                sw.isChecked = Prefs.isAppEnabled(this, app.id)
                bindingApps = false
                if (!checked) toast("감시 앱은 한 개 이상 켜 두어야 합니다")
                return@setOnCheckedChangeListener
            }
            toast(app.label + if (checked) " 콜을 감시합니다" else " 콜은 감시하지 않습니다")
        }
    }

    private fun renderRadar() {
        val radius = Prefs.distLimitMeters(this)
        styleRadiusChip(chipRadius500, radius == Prefs.RADII[0])
        styleRadiusChip(chipRadius1000, radius == Prefs.RADII[1])

        val apps = Prefs.enabledApps(this)
        bindingApps = true
        swCallAlerts.isChecked = Prefs.callAlertsEnabled(this)
        swAppKakao.isChecked = apps.contains(CallApp.KAKAO.id)
        swAppTmap.isChecked = apps.contains(CallApp.TMAP.id)
        swAppLogi.isChecked = apps.contains(CallApp.LOGI.id)
        swAppColma.isChecked = apps.contains(CallApp.COLMA.id)
        swDriverPro.isChecked = Prefs.driverPro(this)
        swDriverCorp.isChecked = Prefs.driverCorp(this)
        bindingApps = false
    }

    private fun styleRadiusChip(chip: TextView, on: Boolean) {
        chip.setTextColor(getColor(if (on) R.color.accent else R.color.muted))
        chip.background = getDrawable(if (on) R.drawable.bg_chip_on else R.drawable.bg_chip_off)
    }

    // ---------------------------------------------------------------- PRO tier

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
                        toast("PRO 지인 무료가 열렸습니다 (서버 확인 완료)")
                        renderTier()
                    }

                    is TrialManager.RedeemResult.Failed -> toast(result.message)
                }
            }
        }
    }

    private fun renderTier() {
        val status = TrialManager.status(this)
        tvTierBadge.text = status.badge
        tvTierLine.text = status.title
        tvTierDesc.text = status.detail
        val colorRes = when (status.tier) {
            TrialManager.Tier.VIP -> R.color.accent
            TrialManager.Tier.TRIAL -> R.color.good
            TrialManager.Tier.BASIC -> R.color.muted
        }
        tvTierBadge.setTextColor(getColor(colorRes))
        tvTierLine.setTextColor(getColor(colorRes))
        tvTierBadge.background = getDrawable(if (status.isPro) R.drawable.bg_pill_good else R.drawable.bg_chip_off)
    }

    // ----------------------------------------------------------------- legal

    /**
     * 설정 아래 약관·안내 4종 — 누르면 공유 서버의 해당 페이지를 연다.
     * 서버 주소는 앱이 쓰는 값(Prefs.serverUrl)을 그대로 따르므로, 서버를 바꿔도 링크가 같이 움직인다.
     */
    private fun setupLegal() {
        findViewById<TextView>(R.id.btnGuide).setOnClickListener { openLegal("/guide") }
        findViewById<TextView>(R.id.btnTerms).setOnClickListener { openLegal("/terms") }
        findViewById<TextView>(R.id.btnPrivacy).setOnClickListener { openLegal("/privacy") }
        findViewById<TextView>(R.id.btnLocTerms).setOnClickListener { openLegal("/location-terms") }
    }

    private fun openLegal(path: String) {
        val base = Prefs.serverUrl(this).trim().trimEnd('/')
        val url = if (base.isEmpty()) "http://175.45.201.150:8082" + path else base + path
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            toast("약관 페이지를 열 수 있는 앱이 없습니다: " + url)
        }
    }

    private fun setupVersion() {
        val name = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (e: Exception) {
            null
        }
        findViewById<TextView>(R.id.tvVersion).text =
            "AI 콜레이더 v" + (name ?: "1.0.7") + "\n" +
                "화면을 읽어 알려 주기만 합니다. 콜 수락·자동 클릭·매크로 기능은 없습니다."
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    // ------------------------------------------------- 복귀 거점(영업·퇴근)

    private fun setupReturnSpots() {
        findViewById<TextView>(R.id.tvWorkSpot).setOnClickListener {
            pickReturnSpot("영업 거점") { key ->
                Prefs.setWorkSpot(this, key)
                renderReturnSpots()
            }
        }
        findViewById<TextView>(R.id.tvHomeSpot).setOnClickListener {
            pickReturnSpot("퇴근 지역") { key ->
                Prefs.setHomeSpot(this, key)
                renderReturnSpots()
            }
        }
    }

    private fun renderReturnSpots() {
        val work = ReturnCatalog.spot(ReturnCatalog.migrateKey(Prefs.workSpot(this)))
        val home = ReturnCatalog.spot(ReturnCatalog.migrateKey(Prefs.homeSpot(this)))
        findViewById<TextView>(R.id.tvWorkSpot).text = work?.name ?: "자동"
        findViewById<TextView>(R.id.tvHomeSpot).text = home?.name ?: "설정 안 함"
    }

    /**
     * 거점 고르기 — 일곱 권역 제목 아래에 그 권역 거점을 가나다 순으로 놀어놓는다.
     * '자동'을 고르면 지금 위치에서 가장 가까운 거점(권역 자동)을 쓴다.
     */
    private fun pickReturnSpot(title: String, onPick: (String?) -> Unit) {
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(4), dp(18), dp(10))
        }
        fun row(text: String, size: Float, bold: Boolean, muted: Boolean, onClick: (() -> Unit)?) {
            val tv = TextView(this).apply {
                this.text = text
                textSize = size
                setTextColor(getColor(if (muted) R.color.muted else R.color.text))
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(if (bold) 10 else 8), 0, dp(if (bold) 2 else 8))
                if (bold) setTypeface(null, android.graphics.Typeface.BOLD)
                if (onClick != null) {
                    isClickable = true
                    background = getDrawable(R.drawable.bg_chip_off)
                    setOnClickListener { onClick() }
                }
            }
            list.addView(tv, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = if (bold) 0 else dp(3) })
        }
        var dialog: AlertDialog? = null
        row("자동 / 설정 안 함", 13f, false, true) {
            onPick(null)
            dialog?.dismiss()
        }
        ReturnCatalog.regions.forEach { region ->
            val inRegion = ReturnCatalog.spotsIn(region)
            row(region + "  " + inRegion.size + "곳", 11f, true, true, null)
            inRegion.forEach { spot ->
                row(spot.name, 13.5f, false, false) {
                    onPick(spot.key)
                    dialog?.dismiss()
                }
            }
        }
        val scroll = ScrollView(this).apply { addView(list) }
        dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(scroll)
            .setNegativeButton("닫기", null)
            .create()
        dialog.show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()
}
