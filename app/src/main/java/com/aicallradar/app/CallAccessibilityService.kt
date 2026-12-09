package com.aicallradar.app

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.CallLogStore
import com.aicallradar.app.data.CallRecord
import com.aicallradar.app.data.PingClient
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.RideTracker
import com.aicallradar.app.data.ZoneLocator
import com.aicallradar.app.parse.CallParser
import com.aicallradar.app.parse.RideParser

/**
 * 기사 앱 화면을 "읽기만" 하는 서비스.
 * 클릭·스와이프·제스처 dispatch 는 코드 어디에도 없다 (자동 수락/매크로 금지 원칙).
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
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        val eventType = e.eventType
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            eventType != AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
        ) {
            return
        }
        val pkg = e.packageName?.toString() ?: return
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
        val parsed = CallParser.parse(texts, CallApp.ofPackage(pkg))

        // 배정 완료 화면이면 운행일지에 자동으로 한 줄 남긴다. (읽기만 한다)
        maybeTrackRide(texts, pkg, now)

        if (parsed == null) {
            // 콜 카드가 사라졌으면(10초 안) 다른 기사에게 알릴 'vanished' 신호를 보낸다.
            maybeSendVanished(now)
            return
        }

        val app = parsed.app

        if (parsed.fp == visibleFp) {
            // 같은 콜 카드가 아직 화면에 보인다 — 사라짐 시계만 갱신한다.
            visibleAt = now
            return
        }

        // 다른 콜이 새로 떴으면 직전 카드는 사라진 것으로 본다.
        maybeSendVanished(now)

        // 콜이 잡힌 순간에는 좌표를 조금 더 촘촘히 받아 핑에 최신 위치를 실어 보낸다.
        ZoneLocator.bumpForCall(this)
        val zone = ZoneLocator.currentZone(this)
        val loc = ZoneLocator.lastLocation(this)
        val record = CallRecord(
            id = now.toString() + "-" + parsed.fp,
            receivedAt = now,
            eventAt = e.eventTime,
            pkg = pkg,
            app = app.id,
            type = parsed.type.id,
            origin = parsed.origin,
            destination = parsed.destination,
            fare = parsed.fare,
            isCash = parsed.isCash,
            netFare = parsed.netFare,
            badges = parsed.badges,
            fp = parsed.fp,
            zoneId = zone?.id ?: "unknown",
            raw = texts.joinToString(" | ").take(400)
        )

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

        val wanted = Prefs.wantsCallType(this, parsed.type.id)
        if (wanted && Prefs.pushEnabled(this)) {
            Notifier.showCaptured(this, record)
        }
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
