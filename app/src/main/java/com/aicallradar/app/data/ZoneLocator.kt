package com.aicallradar.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArraySet

/**
 * 내 위치 찾기.
 *
 * `getLastKnownLocation()` 만 읽으면 기기에 마지막으로 남은(몇 시간 전일 수도 있는) 캐시 좌표만 나오고,
 * 캐시가 비어 있으면 영영 "위치 확인 중" 에 머문다. 그래서 화면이 보이는 동안은 GPS·NETWORK 로
 * 짧은 간격의 위치 요청을 걸어 최신 좌표를 받고, 콜이 잡히는 순간에는 조금 더 촘촘히(4초) 받는다.
 * 배터리를 아끼려고 화면이 가려지면(onPause) 요청을 즉시 내린다.
 */
object ZoneLocator {

    /** 화면을 보고 있는 동안의 위치 요청 간격. */
    private const val VISIBLE_INTERVAL_MS = 8_000L

    /** 콜이 잡힌 직후 잠깐 쓰는 간격. */
    private const val CALL_INTERVAL_MS = 4_000L

    /** 콜 감지 뒤 이만큼만 촘촘히 받고 다시 내린다. */
    private const val CALL_WINDOW_MS = 90_000L

    /** 운행 중(배정~완료) 거리 기록용 요청 간격. */
    private const val RIDE_INTERVAL_MS = 10_000L

    /** 운행이 길어도 이만큼마다 창을 다시 잡는다(한 번에 40분). */
    private const val RIDE_WINDOW_MS = 40L * 60L * 1000L

    private const val MIN_DISTANCE_M = 5f

    /** 정확도가 이보다 나쁜 좌표는 최근 좌표가 있을 때 버린다. */
    private const val BAD_ACCURACY_M = 2_000f

    @Volatile
    private var fixLat = Double.NaN

    @Volatile
    private var fixLon = Double.NaN

    @Volatile
    private var fixAt = 0L

    @Volatile
    private var fixAccuracy = Float.MAX_VALUE

    private val main = Handler(Looper.getMainLooper())
    private val watchers = CopyOnWriteArraySet<() -> Unit>()

    private var appContext: Context? = null
    private var manager: LocationManager? = null
    private var listening = false
    private var visible = false
    private var stopTask: Runnable? = null

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            accept(location)
        }

        override fun onProviderEnabled(provider: String) {}

        override fun onProviderDisabled(provider: String) {}

        @Deprecated("API 29 부터 쓰지 않는다. 구형 기기에서 호출되므로 비워 둔다.")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    fun hasPermission(c: Context): Boolean {
        val fine = c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }

    /** 휴대폰의 위치 서비스 자체가 켜져 있는지(꺼져 있으면 좌표를 절대 받을 수 없다). */
    fun isLocationEnabled(c: Context): Boolean {
        val lm = try {
            c.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        } catch (_: Exception) {
            null
        } ?: return false
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lm.isLocationEnabled
            } else {
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }
        } catch (_: Exception) {
            false
        }
    }

    /** 화면이 보이기 시작할 때. 권한이 있으면 주기 위치 요청을 건다. */
    fun startVisible(c: Context) {
        appContext = c.applicationContext
        visible = true
        ensureUpdates(VISIBLE_INTERVAL_MS)
    }

    /** 화면이 가려지면 위치 요청을 내린다(콜 감지로 잠깐 켜 둔 창은 남겨 둔다). */
    fun stopVisible() {
        visible = false
        if (stopTask == null) stopUpdates()
    }

    /** 콜이 잡힌 순간 — 스팟 거리·내 구역이 최신 좌표로 잡히도록 잠깐 촘촘히 받는다. */
    fun bumpForCall(c: Context) {
        appContext = c.applicationContext
        ensureUpdates(CALL_INTERVAL_MS)
        scheduleStop(CALL_WINDOW_MS)
    }

    /**
     * 운행이 진행되는 동안(배정→완료) 위치를 계속 받는다 — 운행일지의 배정후이동·운행 거리를
     * 재려면 화면이 꺼져 있어도 좌표가 이어져야 한다. 완료되면 [releaseRideHold] 로 내린다.
     */
    fun holdForRide(c: Context, windowMs: Long = RIDE_WINDOW_MS) {
        appContext = c.applicationContext
        ensureUpdates(RIDE_INTERVAL_MS)
        scheduleStop(windowMs)
    }

    /** 운행 완료 — 화면을 보고 있지 않으면 위치 요청을 내린다. */
    fun releaseRideHold() {
        if (!visible) stopUpdates()
    }

    /** 위치가 새로 들어올 때마다 화면을 다시 그리기 위한 구독. */
    fun addWatcher(watcher: () -> Unit) {
        watchers.add(watcher)
    }

    fun removeWatcher(watcher: () -> Unit) {
        watchers.remove(watcher)
    }

    /** 가장 최근 좌표(능동 요청으로 받은 좌표 + 기기에 남은 마지막 좌표 중 최신). */
    fun lastLocation(c: Context): Pair<Double, Double>? = best(c)?.let { it.latitude to it.longitude }

    /** 이 좌표가 언제 잡힌 것인지(ms). 0 이면 아직 없음. */
    fun lastFixAt(): Long = fixAt

    fun currentZone(c: Context): Zone? {
        val loc = best(c) ?: return null
        val near = ZoneCatalog.nearest(loc.latitude, loc.longitude) ?: return null
        return if (near.second <= 3000.0) near.first else null
    }

    // ------------------------------------------------------------ internals

    private fun best(c: Context): Location? {
        if (!hasPermission(c)) return null
        val lm = (c.getSystemService(Context.LOCATION_SERVICE) as? LocationManager)
            ?: manager
            ?: return null
        val cached = bestLastKnown(lm)
        val active = if (fixAt > 0L) Location("aicall-radar").apply {
            latitude = fixLat
            longitude = fixLon
            time = fixAt
            accuracy = fixAccuracy
        } else null
        return when {
            active == null -> cached
            cached == null -> active
            active.time >= cached.time -> active
            else -> cached
        }
    }

    private fun bestLastKnown(lm: LocationManager): Location? {
        var best: Location? = null
        for (provider in listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )) {
            val loc = try {
                lm.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: Exception) {
                null
            } ?: continue
            if (best == null || loc.time > best.time) best = loc
        }
        return best
    }

    private fun ensureUpdates(minTimeMs: Long) {
        val c = appContext ?: return
        if (!hasPermission(c)) return
        val lm = try {
            c.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        } catch (_: Exception) {
            null
        } ?: return
        manager = lm

        // 능동 요청 전에도 기기에 남은 좌표가 있으면 먼저 반영한다.
        bestLastKnown(lm)?.let { seed(it) }

        val providers = ArrayList<String>(2)
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            val enabled = try {
                lm.isProviderEnabled(p)
            } catch (_: Exception) {
                false
            }
            if (enabled) providers.add(p)
        }
        if (providers.isEmpty()) {
            // 위치 서비스 자체가 꺼져 있으면 캐시 좌표만 쓴다.
            notifyWatchers()
            return
        }

        try {
            if (listening) lm.removeUpdates(listener)
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
        listening = false
        for (p in providers) {
            try {
                lm.requestLocationUpdates(p, minTimeMs, MIN_DISTANCE_M, listener, Looper.getMainLooper())
                listening = true
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
        }
    }

    private fun stopUpdates() {
        val lm = manager ?: return
        if (!listening) return
        try {
            lm.removeUpdates(listener)
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
        listening = false
    }

    private fun scheduleStop(windowMs: Long) {
        stopTask?.let { main.removeCallbacks(it) }
        val task = Runnable {
            stopTask = null
            if (!visible) stopUpdates()
        }
        stopTask = task
        main.postDelayed(task, windowMs)
    }

    /** 캐시 좌표를 처음 한 번만 씨앗으로 넣는다(능동 요청 좌표가 오면 그쪽이 이긴다). */
    private fun seed(loc: Location) {
        if (fixAt > 0L) return
        fixLat = loc.latitude
        fixLon = loc.longitude
        fixAt = loc.time.coerceAtMost(System.currentTimeMillis())
        fixAccuracy = loc.accuracy
    }

    private fun accept(loc: Location) {
        if (loc.latitude.isNaN() || loc.longitude.isNaN()) return
        val time = if (loc.time > 0L) loc.time.coerceAtMost(System.currentTimeMillis() + 1_000L) else System.currentTimeMillis()
        if (fixAt > 0L) {
            val fresh = System.currentTimeMillis() - fixAt < 5L * 60L * 1_000L
            if (fresh && loc.accuracy > BAD_ACCURACY_M && loc.accuracy > fixAccuracy) return
            if (time < fixAt) return
        }
        fixLat = loc.latitude
        fixLon = loc.longitude
        fixAt = time
        fixAccuracy = loc.accuracy
        notifyWatchers()
    }

    private fun notifyWatchers() {
        if (watchers.isEmpty()) return
        main.post {
            for (w in watchers) {
                try {
                    w()
                } catch (_: Exception) {
                }
            }
        }
    }

    /** 테스트에서 상태를 초기화한다. */
    fun resetForTest() {
        stopUpdates()
        stopTask?.let { main.removeCallbacks(it) }
        stopTask = null
        visible = false
        appContext = null
        manager = null
        fixLat = Double.NaN
        fixLon = Double.NaN
        fixAt = 0L
        fixAccuracy = Float.MAX_VALUE
        watchers.clear()
    }
}
