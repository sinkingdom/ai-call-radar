package com.aicallradar.app

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.NearbyCall
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.TrialManager
import com.aicallradar.app.data.ZoneLocator
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 내 주변(설정한 반경 500m/1km) 안에서 다른 기사가 잡은 콜을 6~8초마다 서버(`GET /api/recent-calls`)에서 받아
 * 알림으로 띄운다. **음성(TTS) 없이 일반 알림만** 띄우고, 같은 콜은 지문(fp)으로 한 번만 알린다.
 *
 * 접근성 서비스(PRO)나 플로팅 바가 켜져 있을 때 시작되고, 알림을 끄거나 PRO 가 끝나면 스스로 멈춘다.
 */
object NearbyPoller {
    private const val TAG = "NearbyPoller"
    private const val POLL_MS = 7000L
    private const val START_DELAY_MS = 2500L
    private const val FIRST_LOOKBACK_MS = 10_000L
    private const val OVERLAP_MS = 3000L
    private const val SEEN_TTL_MS = 30L * 60L * 1000L
    private const val CONNECT_TIMEOUT_MS = 3000
    private const val READ_TIMEOUT_MS = 3000

    @Volatile
    private var running = false
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var lastPollMs = 0L
    private val seen = LinkedHashMap<String, Long>()

    @Volatile
    var lastStatus: String = "대기"
        private set

    @Synchronized
    fun ensureStarted(c: Context) {
        if (running) return
        if (!Prefs.pushEnabled(c) || !TrialManager.isPro(c)) return
        val app = c.applicationContext
        try {
            val t = HandlerThread("call-radar-nearby").also { it.start() }
            val h = Handler(t.looper)
            thread = t
            handler = h
            lastPollMs = 0L
            running = true
            h.postDelayed(loop(app), START_DELAY_MS)
            Log.i(TAG, "started (${POLL_MS}ms 간격, ${Prefs.distLimitMeters(app)}m)")
        } catch (t: Throwable) {
            Log.w(TAG, "start failed", t)
            running = false
        }
    }

    @Synchronized
    fun stop() {
        if (!running) return
        running = false
        handler?.removeCallbacksAndMessages(null)
        handler = null
        thread?.quitSafely()
        thread = null
        lastStatus = "대기"
    }

    private fun loop(app: Context): Runnable = object : Runnable {
        override fun run() {
            if (!running) return
            if (!Prefs.pushEnabled(app) || !TrialManager.isPro(app)) {
                stop()
                return
            }
            try {
                poll(app)
            } catch (t: Throwable) {
                Log.w(TAG, "poll failed", t)
                lastStatus = "확인 실패: " + t.javaClass.simpleName
            }
            if (running) handler?.postDelayed(this, POLL_MS)
        }
    }

    private fun poll(app: Context) {
        val base = Prefs.serverUrl(app).trim().trimEnd('/')
        if (base.isEmpty()) {
            lastStatus = "서버 주소 없음"
            return
        }
        val loc = ZoneLocator.lastLocation(app)
        if (loc == null) {
            lastStatus = "위치 대기"
            return
        }
        val now = System.currentTimeMillis()
        val since = if (lastPollMs <= 0L) now - FIRST_LOOKBACK_MS else (lastPollMs - OVERLAP_MS)
        val device = Prefs.ensureDeviceId(app)
        val radiusM = Prefs.distLimitMeters(app)
        val url = base + "/api/recent-calls?lat=" + loc.first +
            "&lng=" + loc.second +
            "&radius_m=" + radiusM +
            "&since_ms=" + since +
            "&exclude_device=" + URLEncoder.encode(device, "UTF-8")
        val text = httpGet(url)
        if (text == null) return

        val calls = NearbyCall.parseResponse(text)
        var fired = 0
        for (call in calls) {
            if (call.typeId.isNotEmpty() && !Prefs.wantsCallType(app, call.typeId)) continue
            if (!wantsApp(app, call.app)) continue
            if (rememberSeen(call.fp, now)) continue
            Notifier.showNearby(app, call)
            fired++
        }
        lastPollMs = now
        lastStatus = if (fired > 0) "근처 콜 " + fired + "건 알림" else "근처 콜 대기"
    }

    /** 감시를 끈 앱의 근방 콜은 알리지 않는다. 앱 이름을 모르는 콜은 그대로 알린다. */
    private fun wantsApp(c: Context, appId: String): Boolean {
        if (appId.isBlank()) return true
        if (CallApp.values().none { it.id == appId }) return true
        return Prefs.isAppEnabled(c, appId)
    }

    /** 이미 알린 콜이면 true. 지문은 30분만 기억한다. */
    private fun rememberSeen(fp: String, now: Long): Boolean {
        synchronized(seen) {
            val cutoff = now - SEEN_TTL_MS
            val stale = seen.entries.filter { it.value < cutoff }.map { it.key }
            for (k in stale) seen.remove(k)
            if (seen.containsKey(fp)) return true
            seen[fp] = now
            if (seen.size > 500) {
                val first = seen.keys.firstOrNull()
                if (first != null) seen.remove(first)
            }
            return false
        }
    }

    private fun httpGet(url: String): String? {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                lastStatus = "서버 응답 HTTP " + code
                return null
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: Exception) {
            lastStatus = "서버 연결 실패: " + e.javaClass.simpleName
            Log.w(TAG, "recent-calls failed", e)
            return null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }
}
