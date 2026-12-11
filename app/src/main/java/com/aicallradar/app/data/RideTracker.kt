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

    /**
     * 마지막으로 끝낸 콜 (v1.0.20) — 완료 직후 같은 콜의 배정 화면이 또 읽혀도(정산·종료 잔여 화면)
     * 새 운행일지 줄을 만들지 않는다.
     */
    private var lastFinished: RideEntry? = null

    /** 완료 직후 같은 콜을 다시 안 받는 시간. */
    private const val REPEAT_AFTER_FINISH_MS = 10L * 60L * 1000L

    /** 배정 화면에서 등급을 못 읽었을 때 수신 콜 기록에서 등급을 이어받는 시간 창. */
    private const val INHERIT_WINDOW_MS = 20L * 60L * 1000L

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
        // 같은 콜 화면이 다시 그려진 경우 — 시각은 처음 본 그대로 두고 값만 채운다(v1.0.20: 지문이 달라도).
        if (cur != null && isSameActiveCall(cur, appId, parsed)) {
            cur.lastSeen = nowMs
            if (parsed != null) refresh(c, cur, parsed, lat, lng)
            return
        }
        // 앞 콜이 아직 안 끝난 채 **다른 콜**이 배정됐다 → 앞 콜을 '마지막으로 본 시각'에 끝난 것으로 확정.
        if (cur != null && cur.entry.completedAt == 0L) finalize(c, cur, cur.lastSeen, lastLat, lastLng)

        // 방금 끝낸 콜과 같은 콜의 배정 화면(운행종료 뒤 잔여 화면) — 새 줄을 만들지 않는다.
        val done = lastFinished
        if (cur == null && done != null && parsed != null &&
            done.completedAt > 0L && nowMs - done.completedAt in 0..REPEAT_AFTER_FINISH_MS &&
            done.app == appId && RideDedupe.sameCall(RideDedupe.RideScreen.of(done), screen(parsed))
        ) {
            Log.i(TAG, "assigned right after finish — same call, ignored")
            return
        }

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
        } ?: DrivingLogRepository.entries(c).firstOrNull {
            // 지문이 달라진 같은 콜(화면이 다시 그려진 것) — 열려 있는 그 줄을 이어 쓴다.
            it.completedAt == 0L && it.app == appId && nowMs - it.acceptedAt < RESUME_WINDOW_MS &&
                RideDedupe.sameCall(RideDedupe.RideScreen.of(it), screen(parsed))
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

    /**
     * 지금 추적 중인 콜과 같은 콜의 화면인가.
     *
     * 지문(`fp`)이 같으면 바로 같은 콜이고, 달라도 [RideDedupe] 규칙(앱·출발지·도착지·요금)으로 본다.
     * 같은 앱은 한 콜이 진행 중일 때 새 콜을 줄 수 없으므로, 배정 화면이 또 읽혔다면 그것은
     * 같은 콜을 다시 그린 화면이다(사용자 제보: "한 콜을 잡았는데 두 콜씩 잡혀").
     */
    private fun isSameActiveCall(cur: Active, appId: String, parsed: RideParser.ParsedRide?): Boolean {
        val e = cur.entry
        if (e.completedAt != 0L || e.app != appId) return false
        if (parsed == null) return true          // 요금·주소를 못 읽은 같은 앱 화면 — 새 줄을 만들 수 없다
        if (e.fp.isNotBlank() && parsed.fp == e.fp) return true
        return RideDedupe.sameCall(RideDedupe.RideScreen.of(e), screen(parsed))
    }

    private fun screen(p: RideParser.ParsedRide): RideDedupe.RideScreen =
        RideDedupe.RideScreen(p.app, p.fare, p.origin, p.destination)

    /**
     * 이 화면이 **이미 추적 중인(또는 기기에 열린) 같은 콜**이면 그 운행일지 줄, 아니면 null.
     *
     * 배정 후 3분이 지나 `고객에게 도착알림`을 누르면 그 화면이 배정 완료로 다시 읽히는데,
     * 수신 콜 쪽 3분 중복 창은 이미 지나 있다. 그때 이 함수가 같은 콜을 알려 주어
     * `수신 콜` 에 두 번째 줄이 쌓이는 것을 막는다(v1.0.20).
     */
    fun trackedSameCall(c: Context, appId: String, texts: List<String>, nowMs: Long): RideEntry? {
        val parsed = try {
            RideParser.parse(texts, appId, nowMs)
        } catch (t: Throwable) {
            Log.w(TAG, "tracked check parse failed", t)
            null
        } ?: return null
        synchronized(lock) {
            val cur = active
            if (cur != null && isSameActiveCall(cur, appId, parsed)) return cur.entry
            // 서비스가 다시 떠서 active 가 비었어도, 기기에 완료되지 않은 채 남은 같은 콜 줄이 있으면 같은 콜이다.
            val open = DrivingLogRepository.entries(c).firstOrNull {
                it.completedAt == 0L && it.app == appId && nowMs - it.acceptedAt in 0..RESUME_WINDOW_MS &&
                    (it.fp.isBlank() || it.fp == parsed.fp ||
                        RideDedupe.sameCall(RideDedupe.RideScreen.of(it), screen(parsed)))
            }
            return open
        }
    }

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
        lastFinished = done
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
            // 등급은 화면에 배지로 찍혀 있을 때만 고쳐 쓴다 — 배정 화면에 등급 글자가 없는데도
            // 기본값(일반)으로 덮어쓰면 수신 콜에서 이어받은 등급이 사라진다(v1.0.28).
            grade = if (parsed.gradeFromScreen && parsed.grade.isNotBlank()) parsed.grade else e.grade,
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
            grade = gradeFor(c, parsed, nowMs),
            lat = lat,
            lng = lng
        )
    }

    /**
     * 운행일지에 남길 콜 등급 (v1.0.28).
     *
     * 카카오 T 대리 **배정 완료 화면은 등급을 금액 색으로만 보여 주고 글자로는 찍지 않는다**
     * (2026-12-08 실기기 `IMG_8764`: 글자는 `배정 완료`·주소·`카드 | 확정`·`35,200` 뿐).
     * 그래서 배정 화면에서 등급을 못 읽었으면 **같은 콜의 수신 콜 기록**(콜이 처음 뜬 화면의 등급 배지)을
     * 이어받는다. 이렇게 해야 수신 콜과 운행일지가 같은 등급을 보여 준다(사용자 제보 2026-12-12:
     * "아직도 일반 콜이랑 프리미엄 구분을 못 하는 것 같아").
     */
    private fun gradeFor(c: Context, parsed: RideParser.ParsedRide, nowMs: Long): String {
        if (parsed.gradeFromScreen && parsed.grade.isNotBlank()) return parsed.grade
        return inheritedGrade(c, parsed, nowMs) ?: parsed.grade
    }

    /** 같은 콜의 수신 콜 기록에서 등급만 꺼낸다 — 앱·요금·동네가 맞는 20분 안의 기록. */
    private fun inheritedGrade(c: Context, parsed: RideParser.ParsedRide, nowMs: Long): String? {
        val calls = try {
            CallLogStore.recent(c, 200)
        } catch (t: Throwable) {
            return null
        }
        val want = CallDedupe.places(parsed.origin) + CallDedupe.places(parsed.destination)
        for (r in calls) {
            if (r.app != parsed.app) continue
            val gap = nowMs - r.receivedAt
            if (gap < 0L || gap > INHERIT_WINDOW_MS) continue
            if (!CallDedupe.faresMatch(r.fare, parsed.fare)) continue
            val have = CallDedupe.places(r.origin) + CallDedupe.places(r.destination)
            val overlap = want.isNotEmpty() && have.isNotEmpty() && want.any { it in have }
            val sameCall = RideDedupe.sameCall(
                RideDedupe.RideScreen(parsed.app, parsed.fare, parsed.origin, parsed.destination),
                RideDedupe.RideScreen(r.app, r.fare, r.origin, r.destination)
            )
            if (overlap || sameCall) return r.type
        }
        return null
    }

    /** 테스트용 초기화. */
    fun resetForTest() {
        synchronized(lock) {
            active = null
            lastFinished = null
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
