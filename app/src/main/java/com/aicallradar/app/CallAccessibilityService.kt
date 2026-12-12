package com.aicallradar.app

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.CallDedupe
import com.aicallradar.app.data.CallLogStore
import com.aicallradar.app.data.CallRecord
import com.aicallradar.app.data.CallType
import com.aicallradar.app.data.LogCleanup
import com.aicallradar.app.data.PingClient
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.RidePayment
import com.aicallradar.app.data.RideTap
import com.aicallradar.app.data.RideTracker
import com.aicallradar.app.data.ScreenLabels
import com.aicallradar.app.data.ZoneLocator
import com.aicallradar.app.parse.CallParser
import com.aicallradar.app.parse.RideParser

/**
 * 기사 앱 화면을 "읽기만" 하는 서비스.
 * 클릭·스와이프·제스처 dispatch 는 코드 어디에도 없다 (자동 수락/매크로 금지 원칙).
 *
 * **콜 하나는 수신 기록도 한 건이다**(v1.0.18).
 * 콜이 뜬 화면 → 상세 → 수락 → 길안내로 넘어가며 같은 콜이 3~4건으로 기록·알림되던 것을,
 * ① 수락된 콜의 화면(배정 완료·운행 중·완료)은 새 수신 콜로 세지 않고 운행일지만 갱신하며,
 * ② 그 밖의 화면 전환은 [CallDedupe] 로 같은 콜인지 가려 한 건으로 합친다.
 * 내가 잡은 콜도 처음 잡았을 때 1건으로 `수신 콜`·`레이더`에 들어간다(빼는 것이 아니다).
 *
 * **운행일지는 운행을 마친 콜만**(v1.0.32) — 배정·운행 시작은 [RideTracker] 의 임시 추적일 뿐이고,
 * `운행 완료`(버튼 클릭·정산 화면·운행 중 대기 화면 복귀)를 확인한 순간 한 줄이 생긴다. 취소된 콜은
 * 일지에 남지 않는다.
 */
class CallAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "CallRadarA11y"
        private const val THROTTLE_MS = 700L
        private const val DEDUPE_WINDOW_MS = 5L * 60L * 1000L

        /** 콜 카드가 이 시간 안에 사라지면 '빠진 콜(vanished)' 로 본다. */
        private const val VANISH_WINDOW_MS = 10_000L
    }

    private var lastParseAt = 0L
    private val recentFps = LinkedHashMap<String, Long>()

    /** 지금 화면에 보이는 콜 카드(마지막으로 본 콜) — 사라짐 판정용. */
    private var visibleFp: String? = null
    private var visibleRecord: CallRecord? = null
    private var visibleAt = 0L

    /** 화면을 다시 그려도 같은 콜을 반복 알림하지 않는다(5분). */
    private fun isDuplicate(fp: String, now: Long): Boolean {
        recentFps.entries.removeAll { now - it.value > DEDUPE_WINDOW_MS }
        if (recentFps.containsKey(fp)) return true
        recentFps[fp] = now
        return false
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.i(TAG, "connected · packages=" + Prefs.packages(this))
        Notifier.ensureChannels(this)
        // 근처 콜 알림 폴러는 PRO · 알림 켜짐일 때만 실제로 돈다.
        NearbyPoller.ensureStarted(this)
        // 운행일지 거리 기록용 좌표 콜백(배정~완료 동안만 위치 요청을 유지한다).
        RideTracker.attach(this)
        // v1.0.20 — 예전 버전이 쌓아 둔 중복 줄을 한 번만 정리한다.
        Thread {
            try {
                LogCleanup.ensureMigrated(applicationContext)
            } catch (_: Throwable) {
            }
        }.start()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        val eventType = e.eventType
        val pkg = e.packageName?.toString() ?: return

        // ── 버튼 클릭 — `운행 시작`·`운행 완료` 순간 (v1.0.32) ─────────────────
        // 화면을 700ms 마다 긁어 읽는 방식은 `운행 시작` 을 누르자마자 내비로 넘어가면 `운행중` 화면을
        // 한 번도 못 본다(사용자 제보: 운행일지 `운행 —`). 그래서 누른 버튼의 글자를 클릭 이벤트로
        // 직접 받아 즉시 시각을 찍는다. 클릭은 화면 읽기 제한(쓰로틀)에 걸리지 않게 먼저 처리한다.
        if (eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            onButtonClicked(e, pkg)
            return
        }

        // ── 내비 앱이 앞으로 나옴 — 운행 시작 보조 안전망 (v1.0.32) ──────────────
        // `밀어서 운행시작` 처럼 슬라이드 버튼은 클릭 이벤트가 오지 않는다. `도착알림` 을 거친 콜에서만
        // 내비 전환을 운행 시작으로 본다(배정 직후 `바로 길안내` 는 제외, [RideTracker.onNavOpened]).
        if (RideTap.isNavApp(pkg)) {
            if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                RideTracker.onNavOpened(this, System.currentTimeMillis())
            }
            return
        }

        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            eventType != AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
        ) {
            return
        }
        if (!isWatchedPackage(pkg)) return
        // ⚙️ 설정에서 끈 앱은 화면을 읽지도, 기록·알림하지도 않는다.
        val watchedApp = CallApp.ofPackage(pkg)
        if (watchedApp != null && !Prefs.isAppEnabled(this, watchedApp.id)) return

        val now = System.currentTimeMillis()
        if (now - lastParseAt < THROTTLE_MS) return
        lastParseAt = now

        val root = rootInActiveWindow ?: return
        val texts = ArrayList<String>(96)
        try {
            collect(root, texts, 0)
        } catch (t: Throwable) {
            Log.w(TAG, "screen read failed", t)
            return
        }

        // ── 예약콜 목록·내역 화면 ─────────────────────────────────────────
        // 카카오 T 대리 화면 아래 `예약콜` 탭을 누르면 예약된 콜 목록이 열린다. 그 화면에는 늘어선
        // 예약 콜 카드의 `배정 완료`·등급 배지·화면 이름(`예약콜 리스트`)이 함께 읽혀서, 보기만 해도
        // `프리미엄 → 예약콜 리스트` 같은 가짜 운행이 운행일지에 한 줄씩 쌓였다(사용자 제보 2026-12-12).
        // 예약콜을 **잡았을 때**는 배정 완료 화면이 따로 뜨므로 그 화면은 그대로 읽힌다.
        // 다만 목록 위로 새 콜 제안(수락/거절)이 뜨면 그 콜은 진짜 콜이므로 아래로 내려가 읽는다.
        if (!ScreenLabels.looksLikeLiveOffer(texts) && ScreenLabels.isReservedCallScreen(texts)) {
            visibleFp = null
            visibleRecord = null
            visibleAt = 0L
            Log.i(TAG, "reserved call list — not a ride, skipped")
            return
        }

        // ── 취소된 콜 · 출발지 도착알림 (v1.0.32) ────────────────────────────
        val logbook = Prefs.logbookEnabled(this)
        if (logbook && !ScreenLabels.looksLikeLiveOffer(texts)) {
            if (ScreenLabels.isCancellationNotice(texts)) {
                // 잡았다가 손님이 빼거나 기사가 취소한 콜 — 운행일지에 넣지 않고 임시 추적을 버린다.
                RideTracker.onCancelled(this, now)
                visibleFp = null
                visibleRecord = null
                visibleAt = 0L
                Log.i(TAG, "cancellation notice — draft dropped")
                return
            }
            if (ScreenLabels.isArrivalNotice(texts)) {
                // 도착알림을 거친 콜은 다음 내비 전환을 운행 시작으로 본다(보조 안전망).
                RideTracker.onArrivedPickup(this, RideParser.appForPackage(pkg), now)
            }
        }

        // ── 수락된 콜의 화면(배정 완료 → 운행 중 → 완료) ─────────────────────────
        // 운행일지 시각·거리만 갱신하고, 새 수신 콜로는 세지 않는다.
        val stage = rideStageOf(texts)
        if (stage != null) {
            onRideScreen(stage, texts, pkg, now)
            return
        }

        // ── 콜 대기(콜 받기) 화면으로 복귀 (v1.0.32) ─────────────────────────
        // 운행 중이던 콜이면 `운행 완료` 화면을 못 보고 닫았더라도 여기서 일지를 마무리하고,
        // 운행 시작 전이던 콜이면 취소된 것으로 보고 버린다.
        if (logbook && !looksLikeOffer(texts) && ScreenLabels.isCallWaitingScreen(texts)) {
            RideTracker.onCallWaitingScreen(this, now)
            visibleFp = null
            visibleRecord = null
            visibleAt = 0L
            Log.i(TAG, "call waiting screen — ride bookkeeping done")
            return
        }

        // 단계 표시가 없는 진행·종료 화면(운행종료 확인 팝업·정산내역·도착알림·배정취소)도
        // 새 수신 콜로 세지 않는다(v1.0.20). 콜 제안 화면은 여기서 빼야 진짜 콜을 놓치지 않는다.
        if (!looksLikeOffer(texts) && RideParser.isRideLifecycleScreen(texts)) {
            maybeTrackRide(texts, pkg, now)
            visibleFp = null
            visibleRecord = null
            visibleAt = 0L
            Log.i(TAG, "ride lifecycle screen — not a new incoming call")
            return
        }

        val parsed = CallParser.parse(texts, CallApp.ofPackage(pkg))

        if (parsed == null) {
            // 콜 카드가 사라졌으면(10초 안) 다른 기사에게 알릴 'vanished' 신호를 보낸다.
            maybeSendVanished(now)
            return
        }

        val app = parsed.app

        // 받지 않기로 한 등급(기본: 제휴(070))은 수신 콜로 쌓지도, 서버로 보내지도, 알리지도 않는다(v1.0.19).
        // 카드가 화면에 남아 있는 동안에는 조용히 지나가고, 다음 콜이 뜨면 직전 카드의 사라짐만 정리한다.
        if (!Prefs.wantsCallType(this, parsed.type.id)) {
            if (parsed.fp != visibleFp) maybeSendVanished(now)
            visibleFp = parsed.fp
            visibleRecord = null
            visibleAt = now
            Log.i(TAG, "grade off — skipped ${parsed.type.id} ${parsed.fare}")
            return
        }

        if (parsed.fp == visibleFp) {
            // 같은 콜 카드가 아직 화면에 보인다 — 사라짐 시계만 갱신한다.
            visibleAt = now
            return
        }

        // 같은 콜이 화면만 바뀌어 다시 잡힌 것인가 — 새 콜로 기록하지 않고, 사라짐 신호도 보내지 않는다.
        val known = CallLogStore.findSameCall(
            this,
            CallDedupe.identity(app.id, parsed.fare, parsed.origin, parsed.destination, now)
        )
        if (known != null) {
            val zone = ZoneLocator.currentZone(this)
            val fresh = buildRecord(now, e.eventTime, pkg, parsed, zone?.id ?: "unknown", texts)
            val merged = CallDedupe.enrich(known, fresh)
            if (merged != known) CallLogStore.update(this, merged)
            visibleFp = parsed.fp
            visibleRecord = merged
            visibleAt = now
            Log.i(TAG, "same call (${parsed.fare}) — merged into ${known.id}")
            return
        }

        // 다른 콜이 새로 떴으면 직전 카드는 사라진 것으로 본다.
        maybeSendVanished(now)

        // 콜이 잡힌 순간에는 좌표를 조금 더 촘촘히 받아 핑에 최신 위치를 실어 보낸다.
        ZoneLocator.bumpForCall(this)
        val zone = ZoneLocator.currentZone(this)
        val loc = ZoneLocator.lastLocation(this)
        val record = buildRecord(now, e.eventTime, pkg, parsed, zone?.id ?: "unknown", texts)

        visibleFp = parsed.fp
        visibleRecord = record
        visibleAt = now

        // 같은 콜을 5분 안에 다시 그려도 기록·알림은 한 번만.
        if (isDuplicate(parsed.fp, now)) return

        CallLogStore.append(this, record)
        PingClient.sendPing(
            this,
            record,
            Prefs.ensureDeviceId(this),
            eventType = "seen",
            lat = loc?.first,
            lng = loc?.second
        )

        if (Prefs.pushEnabled(this)) {
            Notifier.showCaptured(this, record)
        }
    }

    /** 화면 글자 → 저장할 콜 1건. */
    private fun buildRecord(
        now: Long,
        eventAt: Long,
        pkg: String,
        parsed: CallParser.Parsed,
        zoneId: String,
        texts: List<String>
    ): CallRecord = CallRecord(
        id = now.toString() + "-" + parsed.fp,
        receivedAt = now,
        eventAt = eventAt,
        pkg = pkg,
        app = parsed.app.id,
        type = parsed.type.id,
        origin = parsed.origin,
        destination = parsed.destination,
        fare = parsed.fare,
        isCash = parsed.isCash,
        netFare = parsed.netFare,
        badges = parsed.badges,
        fp = parsed.fp,
        zoneId = zoneId,
        raw = texts.joinToString(" | ").take(400),
        etaMin = parsed.etaMin
    )

    /** 이 화면이 콜 생애주기의 어디인가 — 콜 화면이 아니거나 콜 뜨는 화면이면 null. */
    private fun rideStageOf(texts: List<String>): RideParser.Stage? {
        val stage = try {
            RideParser.stageOf(texts)
        } catch (t: Throwable) {
            Log.w(TAG, "ride stage failed", t)
            null
        } ?: return null
        // `거절`·`수락` 버튼이 보이면 아직 잡지 않은 콜 뜨는 화면이다.
        // 뒤에 깔린 목록의 `운행중`·`배정 완료` 표시로 판단해 버리면 진짜 콜을 놓친다.
        if (looksLikeOffer(texts)) return null
        return stage
    }

    /** 수락·거절 버튼이 있는 콜 제안 화면인가. */
    private fun looksLikeOffer(texts: List<String>): Boolean = ScreenLabels.looksLikeOffer(texts)

    /**
     * 배정 완료·운행 중·운행 완료 화면.
     *
     * 콜은 이미 잡혔다 — 이 화면들을 새 수신 콜로 기록하면 같은 콜이
     * `수신 콜`·`레이더`·`오늘의 콜`에 2~3건으로 쌓인다. 그래서 여기서는
     * ① 운행일지 갱신([maybeTrackRide])만 하고,
     * ② 배정 완료 화면에서 그 콜을 **처음** 본 경우(콜 뜨는 화면을 놓친 예외)에만 1건 남긴다.
     */
    private fun onRideScreen(stage: RideParser.Stage, texts: List<String>, pkg: String, now: Long) {
        // 운행일지를 갱신하기 **전에** 이미 추적 중인 같은 콜인지 본다 —
        // 이번 화면이 처음 잡힌 콜이면 여기서 null 이고, 그래서 아래 1건 기록이 살아난다.
        val trackedSameCall = if (stage == RideParser.Stage.ASSIGNED) {
            RideTracker.trackedSameCall(this, RideParser.appForPackage(pkg), texts, now)
        } else {
            null
        }
        maybeTrackRide(texts, pkg, now)
        // 같은 콜을 이미 추적 중이면(배정 후 3분이 지나 `고객에게 도착알림`을 누른 화면 등)
        // 수신 콜에 또 넣지 않는다(v1.0.20 — 예전에는 3분 중복 창을 지나 두 번재 줄이 쌓였다).
        if (stage == RideParser.Stage.ASSIGNED && trackedSameCall == null) {
            recordAssignedIfFirstSeen(texts, pkg, now)
        }
        // 화면이 바뀌었으니 '보이던 카드' 는 지운다. 잡힌 콜이므로 vanished 핑은 보내지 않는다.
        visibleFp = null
        visibleRecord = null
        visibleAt = 0L
    }

    /**
     * 콜 뜨는 화면을 놓치고 배정 완료 화면만 읽힌 경우 — 그 콜을 수신 기록 1건으로 남긴다.
     * 이미 3분 안에 같은 콜이 잡혀 있으면 아무 것도 하지 않는다.
     * 이미 잡힌 콜이라 푸시 알림은 띄우지 않는다.
     */
    private fun recordAssignedIfFirstSeen(texts: List<String>, pkg: String, now: Long) {
        val app = CallApp.ofPackage(pkg) ?: return
        val ride = try {
            RideParser.parse(texts, app.id, now)
        } catch (t: Throwable) {
            Log.w(TAG, "assigned parse failed", t)
            null
        } ?: return
        if (ride.stage != RideParser.Stage.ASSIGNED) return
        if (ride.fare <= 0) return

        val identity = CallDedupe.identity(app.id, ride.fare, ride.origin, ride.destination, now)
        if (CallLogStore.findSameCall(this, identity) != null) return

        val zone = ZoneLocator.currentZone(this)
        val loc = ZoneLocator.lastLocation(this)
        val cash = ride.payment == RidePayment.CASH
        val record = CallRecord(
            id = now.toString() + "-" + ride.fp,
            receivedAt = now,
            eventAt = now,
            pkg = pkg,
            app = app.id,
            type = ride.grade.ifBlank { CallType.NORMAL.id },
            origin = ride.origin,
            destination = ride.destination,
            fare = ride.fare,
            isCash = cash,
            netFare = ride.fare - (ride.fare * ride.commissionPct) / 100,
            badges = ride.badges,
            fp = ride.fp,
            zoneId = zone?.id ?: "unknown",
            raw = texts.joinToString(" | ").take(400),
            etaMin = CallParser.etaOf(texts.joinToString(" "))
        )
        // 받지 않기로 한 등급(기본: 제휴(070))은 배정 완료 화면에서도 수신 콜로 남기지 않는다(v1.0.19).
        if (!Prefs.wantsCallType(this, record.type)) return
        isDuplicate(ride.fp, now)
        CallLogStore.append(this, record)
        PingClient.sendPing(
            this,
            record,
            Prefs.ensureDeviceId(this),
            eventType = "seen",
            lat = loc?.first,
            lng = loc?.second
        )
        Log.i(TAG, "assigned-only call recorded once: ${record.origin} → ${record.destination} ${record.fare}")
    }

    /**
     * 기사 앱 화면 → 운행일지 3단계 추적.
     *
     * 배정(잡은 시각·좌표) → 운행 시작(배정후이동) → 운행 완료(운행·총소요·거리) 를
     * [RideTracker] 가 이어서 남긴다. 화면을 읽기만 하고 아무 것도 누르지 않는다.
     */
    private fun maybeTrackRide(texts: List<String>, pkg: String, now: Long) {
        if (!Prefs.logbookEnabled(this)) return
        val appId = RideParser.appForPackage(pkg)
        val stage = try {
            RideParser.stageOf(texts)
        } catch (t: Throwable) {
            Log.w(TAG, "ride stage failed", t)
            null
        } ?: return
        val ride = try {
            RideParser.parse(texts, appId, now)
        } catch (t: Throwable) {
            Log.w(TAG, "ride parse failed", t)
            null
        }
        val loc = ZoneLocator.lastLocation(this)
        RideTracker.onScreen(this, appId, stage, ride, now, loc?.first, loc?.second)
    }

    /** 화면에서 콜 카드가 사라졌을 때 10초 안이면 'vanished' 핑을 보낸다(로컬 기록·알림 없음). */
    private fun maybeSendVanished(now: Long) {
        val record = visibleRecord
        val at = visibleAt
        visibleFp = null
        visibleRecord = null
        visibleAt = 0L
        if (record == null) return
        if (now - at > VANISH_WINDOW_MS) return
        PingClient.sendPing(
            this,
            record,
            Prefs.ensureDeviceId(this),
            eventType = "vanished",
            lat = null,
            lng = null,
            tsMs = now
        )
    }

    /**
     * 기사 앱에서 버튼을 누른 순간 — **누른 노드의 글자로만** 판정한다 (v1.0.32).
     *
     * 화면에 깔린 다른 글자(`도착알림`, `배정 완료`)와 헷갈리지 않게 하려고 [event.text] 와
     * 누른 노드(자식 포함)의 text·contentDescription 만 본다. 읽기만 하고 누르지는 않는다.
     */
    private fun onButtonClicked(e: AccessibilityEvent, pkg: String) {
        val app = CallApp.ofPackage(pkg) ?: return
        if (!Prefs.isAppEnabled(this, app.id)) return
        if (!Prefs.logbookEnabled(this)) return
        val labels = clickedLabels(e)
        if (labels.isEmpty()) return
        val kind = RideTap.kindOfAll(labels) ?: return
        val now = System.currentTimeMillis()
        when (kind) {
            RideTap.Kind.ARRIVED -> RideTracker.onArrivedPickup(this, app.id, now)
            RideTap.Kind.STARTED -> RideTracker.onStartTap(this, app.id, now)
            RideTap.Kind.COMPLETED -> {
                // 로지 `상세배차정보` 의 `완료처리` 버튼은 배정 직후 화면에도 떠 있다 — 운행을 시작한
                // 콜일 때만 완료로 본다(실수로 스친 탭이 0분 운행 줄을 만들지 않게).
                if (labels.any { RideTap.isAmbiguousComplete(it) } && !RideTracker.hasStarted()) {
                    Log.i(TAG, "완료처리 tapped before start — ignored")
                    return
                }
                RideTracker.onCompleteTap(this, app.id, now)
            }
        }
        Log.i(TAG, "button click → $kind ($pkg)")
    }

    /**
     * 클릭 이벤트에서 누른 버튼의 글자를 모은다.
     *
     * 버튼 컨테이너를 누르면 글자가 자식 TextView 에 있는 경우가 있어, 이벤트 글자 + 누른 노드의
     * text·contentDescription + 자식 몇 개까지만 본다(화면 전체를 훑지 않는다).
     */
    private fun clickedLabels(e: AccessibilityEvent): List<String> {
        val out = ArrayList<String>(6)
        fun add(s: CharSequence?) {
            val t = s?.toString()?.trim() ?: return
            if (t.isNotEmpty() && out.size < 8 && !out.contains(t)) out.add(t)
        }
        try {
            for (t in e.text) add(t)
            val src = e.source ?: return out
            add(src.text)
            add(src.contentDescription)
            val n = src.childCount
            for (i in 0 until minOf(n, 6)) {
                val child = try {
                    src.getChild(i)
                } catch (t: Throwable) {
                    null
                } ?: continue
                add(child.text)
                add(child.contentDescription)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "clicked labels read failed", t)
        }
        return out
    }

    override fun onInterrupt() {
        // 사용자가 접근성 서비스를 끄면 여기로 온다. 따로 정리할 상태는 없다.
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        RideTracker.detach()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        RideTracker.detach()
        super.onDestroy()
    }

    /**
     * 감시할 화면인가 — 설정에 적힌 패키지이거나, 티맵·로지·콜마너 계열 패키지이면 감시한다.
     * (설정 화면에 패키지 입력칸이 없어, 계열 이름으로 알아서 잡는다)
     * 이 중 ⚙️ 설정에서 끈 앱은 [onAccessibilityEvent] 에서 걸러 낸다.
     */
    private fun isWatchedPackage(pkg: String): Boolean =
        Prefs.packages(this).contains(pkg) || CallApp.ofPackage(pkg) != null

    private fun collect(node: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int) {
        if (node == null || depth > 24 || out.size >= 300) return
        val text = node.text?.toString()?.trim()
        if (!text.isNullOrEmpty()) out.add(text)
        val desc = node.contentDescription?.toString()?.trim()
        if (!desc.isNullOrEmpty() && desc != text) out.add(desc)
        val count = node.childCount
        for (i in 0 until count) {
            val child = try {
                node.getChild(i)
            } catch (t: Throwable) {
                null
            }
            collect(child, out, depth + 1)
        }
    }
}
