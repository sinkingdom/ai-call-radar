package com.aicallradar.app

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.text.Spannable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.aicallradar.app.data.CallLogStore
import com.aicallradar.app.data.DongGeocoder
import com.aicallradar.app.data.FloatingBarText
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.RankTier
import com.aicallradar.app.data.TrialManager
import com.aicallradar.app.data.ZoneLocator
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.abs

/** 화면 위에 얇은 레이더 바를 띄우는 포그라운드 서비스. */
class FloatingBarService : Service() {

    companion object {
        private const val TAG = "FloatingBar"

        @Volatile
        var isRunning = false

        fun start(c: Context) {
            val intent = Intent(c, FloatingBarService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                c.startForegroundService(intent)
            } else {
                c.startService(intent)
            }
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, FloatingBarService::class.java))
        }
    }

    private lateinit var wm: WindowManager
    private var root: LinearLayout? = null
    private var label: TextView? = null
    private lateinit var lp: WindowManager.LayoutParams

    private val handler = Handler(Looper.getMainLooper())
    private var startRawY = 0f
    private var startY = 0
    private var moved = false

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 15000L)
        }
    }

    /** AI 예상 순위(4단계) — 서버 요약을 60초에 한 번만 받아 둔다. */
    @Volatile
    private var rankTier: RankTier? = null
    @Volatile
    private var rankAt = 0L
    private val net = Executors.newSingleThreadExecutor { r ->
        Thread(r, "float-rank").also { it.isDaemon = true }
    }

    override fun onCreate() {
        super.onCreate()
        Notifier.ensureChannels(this)
        startForeground(Notifier.SERVICE_NOTI_ID, Notifier.serviceNotification(this))
        // 플로팅 바는 PRO 전용 (7일 무료 체험 또는 지인 무료 코드)
        if (!TrialManager.isPro(this)) {
            Prefs.setFloatEnabled(this, false)
            stopSelf()
            return
        }
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        addBar()
        handler.post(tick)
        isRunning = true
        // 근처 콜 알림 폴러 — PRO · 알림 켜짐일 때만 돈다.
        NearbyPoller.ensureStarted(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try {
            net.shutdownNow()
        } catch (_: Exception) {
        }
        removeBar()
        isRunning = false
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun addBar() {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(8), dp(8))
            background = resources.getDrawable(R.drawable.bg_float_bar, theme)
        }

        val labelView = TextView(this).apply {
            setTextColor(resources.getColor(R.color.text, theme))
            textSize = 12f
            // 동네·반경·앱별 건수·등급이 한 줄에 다 안 들어갈 때 앱이 잘려 나가지 않도록 두 줄까지 받는다.
            maxLines = 2
        }
        labelView.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startRawY = ev.rawY
                    startY = lp.y
                    moved = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dy = ev.rawY - startRawY
                    if (abs(dy) > dp(6)) moved = true
                    if (moved) {
                        val maxY = resources.displayMetrics.heightPixels - dp(80)
                        lp.y = (startY + dy.toInt()).coerceIn(-dp(8), maxY)
                        try {
                            wm.updateViewLayout(root, lp)
                        } catch (_: Exception) {
                        }
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (!moved) openMain()
                    true
                }

                else -> false
            }
        }

        val close = TextView(this).apply {
            text = "✕"
            setTextColor(resources.getColor(R.color.muted, theme))
            textSize = 13f
            setPadding(dp(10), dp(2), dp(6), dp(2))
            // 화면 위 바의 `✕` — 이 서비스(위쪽 바)만 닫는다. 웹 페이지의 아래쪽 `#floatBar` 는
            // 페이지 쪽 일이라 앱이 건드리지 않는다(v1.0.27에서 두 바의 닫기를 분리).
            setOnClickListener {
                Prefs.setFloatEnabled(this@FloatingBarService, false)
                stopSelf()
            }
        }

        bar.addView(labelView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(
            close,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        lp = WindowManager.LayoutParams(
            resources.displayMetrics.widthPixels - dp(24),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(44)
        }

        try {
            wm.addView(bar, lp)
            root = bar
            label = labelView
        } catch (t: Throwable) {
            Log.w(TAG, "overlay add failed", t)
            stopSelf()
            return
        }
        refresh()
    }

    private fun refresh() {
        if (!TrialManager.isPro(this)) {
            // 이용권이 끝났으면 플로팅 바도 내린다
            Prefs.setFloatEnabled(this, false)
            stopSelf()
            return
        }
        val now = System.currentTimeMillis()
        val records = CallLogStore.recent(this, 200)
        // 켜 둔 콜 앱만 앱별로 센다 — 꺼 둔 앱은 0 으로도 보이지 않는다.
        val enabled = Prefs.enabledApps(this)
        val counts = FloatingBarText.counts(records, enabled, now, FloatingBarText.WINDOW_MS)
        val dong = FloatingBarText.dongOrDefault(currentDong(), Prefs.lastDong(this))
        refreshRank()
        val tier = rankTier
        val text = FloatingBarText.label(
            dong = dong,
            enabled = enabled,
            counts = counts,
            radius = Prefs.radiusLabel(this),
            tier = compactTier(),
            rankTier = RankTier.labelOf(tier)
        )
        val tv = label ?: return
        if (tier == null) {
            tv.text = text
        } else {
            // 순위 단계만 그 단계 색으로 — 나머지는 기본 글자색.
            val sp = SpannableString(text)
            val i = text.lastIndexOf(tier.label)
            if (i >= 0) {
                sp.setSpan(
                    ForegroundColorSpan(tier.color), i, i + tier.label.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            tv.text = sp
        }
    }

    /**
     * 서버 `/api/summary` 의 내 반경 집계로 AI 예상 순위 단계를 갱신한다(60초에 한 번).
     *
     * 순번 숫자는 화면에 쓰지 않는다 — [RankTier] 가 4단계 말로 바꿔 준다.
     * 서버에 못 닿으면 마지막으로 받은 단계를 그대로 둔다.
     */
    private fun refreshRank() {
        val now = System.currentTimeMillis()
        if (now - rankAt < 60_000L) return
        val loc = try {
            ZoneLocator.lastLocation(this)
        } catch (_: Exception) {
            null
        } ?: return
        val base = Prefs.serverUrl(this).trim().trimEnd('/')
        if (base.isEmpty()) return
        rankAt = now
        val url = base + "/api/summary?lat=" + loc.first + "&lng=" + loc.second +
            "&radius=" + Prefs.distLimitMeters(this)
        net.execute {
            val text = httpGet(url)
            if (text != null) {
                val tier = try {
                    RankTier.fromSummary(JSONObject(text).optJSONObject("near"))
                } catch (_: Exception) {
                    null
                }
                if (tier != null && tier != rankTier) {
                    rankTier = tier
                    handler.post { refresh() }
                }
            }
        }
    }

    private fun httpGet(url: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3000
                readTimeout = 3000
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    /** 바에 넣을 짧은 등급 이름 — 긴 배지(`PRO 무료 체험 D-6`)는 앱별 건수를 밀어낸다. */
    private fun compactTier(): String = when (TrialManager.status(this).tier) {
        TrialManager.Tier.TRIAL -> "무료 체험"
        TrialManager.Tier.VIP -> "지인 무료"
        TrialManager.Tier.BASIC -> "BASIC"
    }

    /**
     * 지금 서 있는 동네 이름. 기기에 남은 좌표로 [DongGeocoder] 캐시를 먼저 보고,
     * 캐시가 비었으면 조회를 걸어 둔다(결과가 오면 그때 다시 그린다). 없으면 null.
     */
    private fun currentDong(): String? {
        val loc = try {
            ZoneLocator.lastLocation(this)
        } catch (_: Exception) {
            null
        } ?: return null
        val (lat, lon) = loc
        val known = DongGeocoder.current(lat, lon)
        if (known != null) {
            if (known != Prefs.lastDong(this)) Prefs.setLastDong(this, known)
            return known
        }
        DongGeocoder.request(this, lat, lon) {
            handler.post { refresh() }
        }
        return null
    }

    private fun openMain() {
        try {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        } catch (_: Exception) {
        }
    }

    private fun removeBar() {
        val view = root ?: return
        try {
            wm.removeView(view)
        } catch (_: Exception) {
        }
        root = null
        label = null
    }
}
