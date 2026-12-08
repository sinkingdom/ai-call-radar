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
import com.aicallradar.app.data.ZoneLocator
import com.aicallradar.app.parse.CallParser

/**
 * 기사 앱 화면을 "읽기만" 하는 서비스.
 * 클릭·스와이프·제스처 dispatch 는 코드 어디에도 없다 (자동 수락/매크로 금지 원칙).
 */
class CallAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "CallRadarA11y"
        private const val THROTTLE_MS = 700L
        private const val DEDUPE_WINDOW_MS = 5L * 60L * 1000L
    }

    private var lastParseAt = 0L
    private val recentFps = LinkedHashMap<String, Long>()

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
        if (!Prefs.packages(this).contains(pkg)) return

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
        val parsed = CallParser.parse(texts) ?: return
        if (isDuplicate(parsed.fp, now)) return

        val app = appForPackage(pkg)
        if (!Prefs.enabledApps(this).contains(app.id)) return

        val zone = ZoneLocator.currentZone(this)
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
        CallLogStore.append(this, record)
        PingClient.sendPing(this, record, Prefs.ensureDeviceId(this))

        val wanted = app != CallApp.KAKAO || Prefs.kakaoTypes(this).contains(parsed.type.id)
        if (wanted && Prefs.pushEnabled(this)) {
            Notifier.showCaptured(this, record)
        }
    }

    override fun onInterrupt() {
        // 사용자가 접근성 서비스를 끄면 여기로 온다. 따로 정리할 상태는 없다.
    }

    private fun appForPackage(pkg: String): CallApp {
        val p = pkg.lowercase()
        return when {
            p.contains("kakao") -> CallApp.KAKAO
            p.contains("tmap") -> CallApp.TMAP
            p.contains("colma") || p.contains("callman") -> CallApp.COLMA
            p.contains("logi") || p.contains("roji") -> CallApp.LOGI
            else -> CallApp.KAKAO
        }
    }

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
