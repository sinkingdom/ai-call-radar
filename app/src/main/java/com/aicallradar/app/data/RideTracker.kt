package com.aicallradar.app.data

import android.content.Context
import android.util.Log
import com.aicallradar.app.parse.RideParser
import kotlin.math.roundToInt

/**
 * 콜 하나의 생애주기를 따라가며 배정시각·운행시작·완료시각과 거리를 남긴다.
 *
 * - **배정**: 잡힌 화면을 처음 본 시각 = 배정시각. 그때의 GPS 도 같이 저장한다.
 * - **운행 시작**: `운행중`·`탑승완료` 화면 → 배정후이동(분·m) 을 채운다.
 * - **운행 완료**: `도착완료`·`정산` 화면 → 운행(분)·총소요(분)·운행거리(km) 를 채운다.
 * - **콜 간 대기·자리이동**: 직전 콜이 끝난 시각/지점 → 이번 콜 배정 시각/지점.
 *
 * 화면을 읽기만 하며 아무 것도 누르지 않는다. 시간·거리는 기기 안에서만 쓰인다.
 */
object RideTracker {

    private const val TAG = "RideTracker"

    /** 서비스가 다시 떠도 같은 콜을 이어 볼 수 있는 시간 창. */
    private const val RESUME_WINDOW_MS = 3L * 60L * 60L * 1000L

    /** 좌표가 이보다 크게 튀면(수 km) 거리 누적에서 버린다. */
    private const val MAX_STEP_M = 3_000.0

    private class Active(
        var entry: RideEntry,
        var lastSeen: Long,
        /** 배정 순간의 누적 주행거리(m) — 배정후이동 계산 기준. */
        val pathAtAssign: Double,
        /** 운행 시작 순간의 누적 주행거리(m). -1 이면 아직 시작 전. */
        var pathAtStart: Double
    )

    private val lock = Any()
    private var active: Active? = null
    private var watcher: (() -> Unit)? = null
    private var pathM = 0.0
    private var lastLat = Double.NaN
    private var lastLng = Double.NaN

    /** 접근성 서비스가 떠 있는 동안 위치 콜백을 받아 거리를 누적한다. */
    fun attach(c: Context) {
        val ctx = c.applicationContext
        detach()
        val w: () -> Unit = {
            ZoneLocator.lastLocation(ctx)?.let { p -> onFix(p.first, p.second) }
        }
        watcher = w
        ZoneLocator.addWatcher(w)
        ZoneLocator.lastLocation(ctx)?.let { p -> onFix(p.first, p.second) }
    }

    fun detach() {
        watcher?.let { ZoneLocator.removeWatcher(it) }
        watcher = null
    }

    /** 새 좌표 — 마지막 좌표에서 움직인 만큼 누적한다(튀는 좌표는 버린다). */
    fun onFix(lat: Double, lng: Double) {
        if (lat.isNaN() || lng.isNaN()) return
        synchronized(lock) {
            if (!lastLat.isNaN() && !lastLng.isNaN()) {
                val step = GeoMath.distanceM(lastLat, lastLng, lat, lng)
                if (step in 0.8..MAX_STEP_M) pathM += step
            }
            lastLat = lat
            lastLng = lng
        }
    }

    /** 지금까지 누적한 주행거리(m) — 화면·테스트 확인용. */
    fun pathMeters(): Double = synchronized(lock) { pathM }

    /**
     * 기사 앱 화면 한 장면.
     *
     * @param parsed 요금·주소까지 읽힌 콜(못 읽었으면 null — 단계만으로도 시각은 남긴다)
     */
    fun onScreen(
        c: Context,
        appId: String,
        stage: RideParser.Stage,
        parsed: RideParser.ParsedRide?,
        nowMs: Long,
        lat: Double?,
        lng: Double?
    ) {
        synchronized(lock) {
            try {
                when (stage) {
                    RideParser.Stage.ASSIGNED -> onAssigned(c, appId, parsed, nowMs, lat, lng)
                    RideParser.Stage.STARTED -> onStarted(c, appId, nowMs, lat, lng)
                    RideParser.Stage.COMPLETED -> onCompleted(c, appId, nowMs, lat, lng)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "track failed", t)
            }
        }
    }

    // ------------------------------------------------------------------ stages

    private fun onAssigned(
        c: Context,
        appId: String,
        parsed: RideParser.ParsedRide?,
        nowMs: Long,
        lat: Double?,
        lng: Double?
    ) {
        val cur = active
        // 같은 콜 화면이 다시 그려진 경우 — 시각은 처음 본 그대로 두고 값만 채운다.
        if (cur != null && cur.entry.completedAt == 0L && cur.entry.app == appId &&
            (parsed == null || cur.entry.fp.isBlank() || parsed.fp == cur.entry.fp)
        ) {
            cur.lastSeen = nowMs
            if (parsed != null) refresh(c, cur, parsed, lat, lng)
            return
        }
        // 앞 콜이 아직 안 끝난 채 새 콜이 배정됐다 → 앞 콜을 '마지막으로 본 시각'에 끝난 것으로 확정.
        if (cur != null && cur.entry.completedAt == 0L) finalize(c, cur, cur.lastSeen, lastLat, lastLng)

        if (parsed == null) return // 요금·주소를 못 읽은 배정 화면 — 시각만으로는 한 줄을 만들 수 없다
        val draft = newEntry(c, parsed, nowMs, lat, lng)
        if (DrivingLogRepository.appendIfNew(c, draft)) {
            active = Active(draft, nowMs, pathM, -1.0)
            ZoneLocator.holdForRide(c)
            Log.i(TAG, "assigned: ${draft.origin} → ${draft.destination} ${draft.fare}")
            return
        }
        // 이미 저장된 콜(서비스 재시작 등) — 그 줄을 이어 쓴다.
        val existing = DrivingLogRepository.entries(c).firstOrNull {
            it.fp == draft.fp && nowMs - it.acceptedAt < RESUME_WINDOW_MS && it.completedAt == 0L
        }
        if (existing != null) {
            active = Active(existing, nowMs, pathM, if (existing.startedAt > 0L) pathM else -1.0)
            ZoneLocator.holdForRide(c)
        }
    }

    private fun onStarted(c: Context, appId: String, nowMs: Long, lat: Double?, lng: Double?) {
        val cur = active ?: return
        if (cur.entry.app != appId || cur.entry.completedAt > 0L) return
        cur.lastSeen = nowMs
        if (cur.entry.startedAt > 0L) return
        val pickup = if (cur.pathAtStart < 0 && pathM > cur.pathAtAssign) {
            (pathM - cur.pathAtAssign).toInt()
        } else null
        val started = cur.entry.copy(
            startedAt = nowMs,
            pickupDistM = pickup,
            lat = cur.entry.lat ?: lat,
            lng = cur.entry.lng ?: lng
        )
        cur.pathAtStart = pathM
        cur.entry = started
        DrivingLogRepository.update(c, started)
        Log.i(TAG, "started: ${started.origin} → ${started.destination} (배정후이동 ${pickup ?: "-"}m)")
    }

    private fun onCompleted(c: Context, appId: String, nowMs: Long, lat: Double?, lng: Double?) {
        val cur = active ?: return
        if (cur.entry.app != appId || cur.entry.completedAt > 0L) return
        finalize(c, cur, nowMs, lat, lng)
    }

    // --------------------------------------------------------------- internal

    private fun finalize(c: Context, cur: Active, endMs: Long, lat: Double?, lng: Double?) {
        val rideKm = if (cur.pathAtStart >= 0 && pathM > cur.pathAtStart) {
            GeoMath.toKm(pathM - cur.pathAtStart)
        } else null
        val end = maxOf(endMs, cur.entry.acceptedAt)
        val done = cur.entry.copy(completedAt = end, rideDistKm = rideKm)
        DrivingLogRepository.update(c, done)
        val endLat = lat?.takeUnless { it.isNaN() } ?: lastLat
        val endLng = lng?.takeUnless { it.isNaN() } ?: lastLng
        Prefs.setLastRideEnd(c, endLat, endLng, end)
        if (active === cur) active = null
        ZoneLocator.releaseRideHold()
        Log.i(TAG, "completed: ${done.origin} → ${done.destination} (총소요 ${done.totalMin ?: "-"}분, ${rideKm ?: "-"}km)")
        // 복귀 안내 — 콜을 마친 자리에서 가장 가까운 복귀 스팟·정류장·역을 알림으로 띄운다.
        try {
            ReturnGuide.notifyAfterRide(c, endLat, endLng, end)
        } catch (t: Throwable) {
            Log.w(TAG, "return guide failed", t)
        }
    }

    /** 다시 그려진 배정 화면에서 등급·요금이 더 정확해졌으면 고쳐 쓴다. */
    private fun refresh(c: Context, cur: Active, parsed: RideParser.ParsedRide, lat: Double?, lng: Double?) {
        val e = cur.entry
        val updated = e.copy(
            fare = if (parsed.fare > 0) parsed.fare else e.fare,
            payment = parsed.payment,
            commissionPct = parsed.commissionPct,
            origin = parsed.origin.ifBlank { e.origin },
            destination = parsed.destination.ifBlank { e.destination },
            grade = parsed.grade.ifBlank { e.grade },
            lat = e.lat ?: lat,
            lng = e.lng ?: lng
        )
        if (updated != e) {
            cur.entry = updated
            DrivingLogRepository.update(c, updated)
        }
    }

    /**
     * 배정 화면 한 장 → 저장할 새 줄.
     * 직전 콜이 있으면 그 콜이 끝난 때/자리에서 이번 배정까지의 대기(분)·자리이동(km) 을 같이 넣는다.
     */
    private fun newEntry(
        c: Context,
        parsed: RideParser.ParsedRide,
        nowMs: Long,
        lat: Double?,
        lng: Double?
    ): RideEntry {
        val shift = ShiftClock.shiftDate(nowMs)
        val prev = DrivingLogRepository.entries(c)
            .firstOrNull { it.acceptedAt < nowMs - 30_000L && it.shiftDate == shift }

        var waitMin: Int? = null
        var idleKm: Double? = null
        if (prev != null) {
            val gap = ((nowMs - prev.endAt) / 60_000L).toInt()
            if (gap in 0..600) waitMin = gap
            val prevLat = Prefs.lastRideEndLat(c)
            val prevLng = Prefs.lastRideEndLng(c)
            if (prevLat != null && prevLng != null && lat != null && lng != null) {
                idleKm = GeoMath.toKm(GeoMath.distanceM(prevLat, prevLng, lat, lng))
            } else if (prev.lat != null && prev.lng != null && lat != null && lng != null) {
                idleKm = GeoMath.toKm(GeoMath.distanceM(prev.lat!!, prev.lng!!, lat, lng))
            }
        }

        return RideEntry(
            id = "ride-" + nowMs + "-" + parsed.fp,
            acceptedAt = nowMs,
            app = parsed.app,
            origin = parsed.origin,
            destination = parsed.destination,
            fare = parsed.fare,
            payment = parsed.payment,
            commissionPct = parsed.commissionPct,
            insurance = Prefs.insurancePerRide(c),
            fp = parsed.fp,
            auto = true,
            waitMin = waitMin,
            idleDistKm = idleKm,
            grade = parsed.grade,
            lat = lat,
            lng = lng
        )
    }

    /** 테스트용 초기화. */
    fun resetForTest() {
        synchronized(lock) {
            active = null
            pathM = 0.0
            lastLat = Double.NaN
            lastLng = Double.NaN
        }
        detach()
    }

    /** 지금 추적 중인 콜이 있는지. */
    fun hasActive(): Boolean = synchronized(lock) { active != null }

    private fun round1(v: Double): Double = (v * 10).roundToInt() / 10.0
}
