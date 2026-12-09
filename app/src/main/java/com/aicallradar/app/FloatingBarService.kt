package com.aicallradar.app

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.aicallradar.app.data.CallLogStore
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.TrialManager
import com.aicallradar.app.data.ZoneLocator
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
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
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
        var last15 = 0
        for (r in records) {
            if (now - r.receivedAt <= 15L * 60L * 1000L) last15++
        }
        val zoneName = ZoneLocator.currentZone(this)?.name ?: "내 구역"
        val tier = TrialManager.status(this).badge
        label?.text = "📍 " + zoneName + " · 🔥 " + Prefs.radiusLabel(this) + " 최근 15분 " + last15 + "건 · " + tier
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
