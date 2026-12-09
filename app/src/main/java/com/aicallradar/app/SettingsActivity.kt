package com.aicallradar.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.EditText
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.TrialManager

/**
 * ⚙️ 설정 — 기사님이 실제로 켜고 끄는 것만 둔다.
 *  - 필수 권한 4종(접근성·위치·다른 앱 위에 표시·알림)
 *  - 플로팅 바 ON/OFF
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

    private lateinit var swFloat: Switch

    private lateinit var tvTierBadge: TextView
    private lateinit var tvTierLine: TextView
    private lateinit var tvTierDesc: TextView
    private lateinit var etVip: EditText
    private lateinit var btnVip: TextView

    private var bindingSwitch = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        bindViews()

        findViewById<TextView>(R.id.btnBack).setOnClickListener { finish() }
        setupChecklist()
        setupFloat()
        setupTier()
        setupLegal()
        setupVersion()
    }

    override fun onResume() {
        super.onResume()
        renderChecklist()
        renderTier()
        // 화면에 다시 돌아올 때마다 스위치 리스너가 서비스를 또 띄우지 않게 값만 맞춘다.
        bindingSwitch = true
        swFloat.isChecked = Prefs.floatEnabled(this) && AppPermissions.overlay(this) &&
            TrialManager.isPro(this)
        bindingSwitch = false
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

        swFloat = findViewById(R.id.swFloat)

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

    // ----------------------------------------------------------- floating bar

    private fun setupFloat() {
        swFloat.setOnCheckedChangeListener { _, checked ->
            if (bindingSwitch) return@setOnCheckedChangeListener
            if (checked && !TrialManager.isPro(this)) {
                swFloat.isChecked = false
                toast("플로팅 바는 PRO 기능입니다. 무료 체험 중이거나 지인 코드를 등록하면 쓸 수 있어요")
                return@setOnCheckedChangeListener
            }
            if (checked && !AppPermissions.overlay(this)) {
                swFloat.isChecked = false
                toast("'다른 앱 위에 표시' 권한을 먼저 허용해 주세요")
                AppPermissions.openOverlay(this)
                return@setOnCheckedChangeListener
            }
            Prefs.setFloatEnabled(this, checked)
            if (checked) {
                FloatingBarService.start(this)
            } else {
                FloatingBarService.stop(this)
            }
        }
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
                        toast(
                            if (result.verifiedByServer) "PRO 지인 무료가 열렸습니다"
                            else "PRO 지인 무료로 열렸습니다 (서버 미연결 · 기기에만 등록)"
                        )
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
            "AI 콜레이더 v" + (name ?: "1.0.4") + "\n" +
                "화면을 읽어 알려 주기만 합니다. 콜 수락·자동 클릭·매크로 기능은 없습니다."
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
