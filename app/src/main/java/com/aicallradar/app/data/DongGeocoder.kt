package com.aicallradar.app.data

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 현재 좌표의 구·동 이름을 [Geocoder] 로 찾아 캐시한다.
 *
 * - 조회는 메인 스레드에서 부르지 않는다(Geocoder 는 네트워크를 타고 느릴 수 있다).
 * - 마지막으로 이름을 찾은 지점에서 150m 넘게 움직였을 때만 다시 조회한다 — 같은 자리에서
 *   4초마다 화면을 다시 그려도 지오코딩은 한 번만 나간다.
 * - 네트워크가 없어 실패하면 그 자리에서는 30초에 한 번만 다시 시도한다.
 * - API 33 부터는 비동기 `getFromLocation(lat, lng, 1, listener)` 를, 그 아래는 백그라운드 스레드의
 *   동기 호출을 쓴다.
 */
object DongGeocoder {

    private const val RETRY_MS = 30_000L
    private const val IN_FLIGHT_TIMEOUT_MS = 20_000L

    @Volatile
    private var label: String? = null

    @Volatile
    private var labelLat = Double.NaN

    @Volatile
    private var labelLon = Double.NaN

    @Volatile
    private var inFlight = false

    @Volatile
    private var queryStartedAt = 0L

    @Volatile
    private var lastTryAt = 0L

    @Volatile
    private var lastTryLat = Double.NaN

    @Volatile
    private var lastTryLon = Double.NaN

    @Volatile
    private var lastTryFailed = false

    /** 새 이름이 도착했을 때 화면을 다시 그리라고 알려 주는 콜백(메인 스레드에서 부른다). */
    @Volatile
    private var onNewLabel: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())

    private val worker by lazy {
        Executors.newSingleThreadExecutor { r ->
            Thread(r, "dong-geocoder").also { it.isDaemon = true }
        }
    }

    /** 이 좌표에 쓸 수 있는 이름(150m 안에서 찾은 것) — 아직 없으면 null. 조회는 하지 않는다. */
    fun current(lat: Double, lon: Double): String? {
        val known = label ?: return null
        if (!DongLabel.movedEnough(lat, lon, labelLat, labelLon)) return known
        return null
    }

    /**
     * 좌표의 구·동 이름이 없거나 오래됐으면 조회를 건다.
     * [onNew] 는 새 이름이 도착했을 때 한 번 불린다(이미 캐시로 충분하면 부르지 않는다).
     */
    fun request(c: Context, lat: Double, lon: Double, onNew: (() -> Unit)? = null) {
        if (lat.isNaN() || lon.isNaN()) return
        if (onNew != null) onNewLabel = onNew

        val known = label
        if (known != null && !DongLabel.movedEnough(lat, lon, labelLat, labelLon)) return

        val now = System.currentTimeMillis()
        if (inFlight && now - queryStartedAt < IN_FLIGHT_TIMEOUT_MS) return

        if (lastTryFailed && now - lastTryAt < RETRY_MS &&
            !DongLabel.movedEnough(lat, lon, lastTryLat, lastTryLon)
        ) {
            return
        }
        start(c.applicationContext, lat, lon, now)
    }

    private fun start(app: Context, lat: Double, lon: Double, now: Long) {
        inFlight = true
        queryStartedAt = now
        lastTryAt = now
        lastTryLat = lat
        lastTryLon = lon
        lastTryFailed = false

        if (!Geocoder.isPresent()) {
            inFlight = false
            lastTryFailed = true
            return
        }
        val geocoder = try {
            Geocoder(app, Locale.KOREA)
        } catch (_: Exception) {
            null
        }
        if (geocoder == null) {
            inFlight = false
            lastTryFailed = true
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val listener = object : Geocoder.GeocodeListener {
                override fun onGeocode(addresses: MutableList<Address>) {
                    deliver(lat, lon, addresses.firstOrNull()?.let { nameOf(it) })
                }

                override fun onError(errorMessage: String?) {
                    deliver(lat, lon, null)
                }
            }
            try {
                geocoder.getFromLocation(lat, lon, 1, listener)
            } catch (_: Exception) {
                deliver(lat, lon, null)
            }
        } else {
            try {
                worker.execute {
                    val name = try {
                        @Suppress("DEPRECATION")
                        geocoder.getFromLocation(lat, lon, 1)?.firstOrNull()?.let { nameOf(it) }
                    } catch (_: Exception) {
                        null
                    }
                    main.post { deliver(lat, lon, name) }
                }
            } catch (_: Exception) {
                deliver(lat, lon, null)
            }
        }
    }

    private fun nameOf(address: Address): String? {
        val lines = ArrayList<String?>(4)
        val last = address.maxAddressLineIndex
        if (last >= 0) {
            for (i in 0..last) {
                try {
                    lines.add(address.getAddressLine(i))
                } catch (_: Exception) {
                }
            }
        }
        // 줄이 도로명만 줄 때를 대비해 필드(시·구·지역명)로 만든 주소도 한 줄 더 넣는다.
        val parts = listOf(address.locality, address.subLocality, address.featureName)
            .filter { !it.isNullOrBlank() }
        if (parts.isNotEmpty()) lines.add(parts.joinToString(" "))
        return DongLabel.fromAddressLines(lines)
    }

    private fun deliver(lat: Double, lon: Double, name: String?) {
        main.post {
            inFlight = false
            queryStartedAt = 0L
            if (name != null) {
                label = name
                labelLat = lat
                labelLon = lon
                lastTryFailed = false
                onNewLabel?.let {
                    try {
                        it()
                    } catch (_: Exception) {
                    }
                }
            } else {
                lastTryFailed = true
            }
        }
    }

    /** 테스트에서 상태를 초기화한다. */
    fun resetForTest() {
        label = null
        labelLat = Double.NaN
        labelLon = Double.NaN
        inFlight = false
        queryStartedAt = 0L
        lastTryAt = 0L
        lastTryLat = Double.NaN
        lastTryLon = Double.NaN
        lastTryFailed = false
        onNewLabel = null
    }
}
