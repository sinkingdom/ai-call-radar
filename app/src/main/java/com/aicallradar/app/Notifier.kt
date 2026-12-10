package com.aicallradar.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.aicallradar.app.data.CallRecord
import com.aicallradar.app.data.CallTypeSpans
import com.aicallradar.app.data.CallTypeStyle
import com.aicallradar.app.data.Money
import com.aicallradar.app.data.NearbyCall
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.ReturnGuide

object Notifier {
    const val CH_SERVICE = "radar_service"
    const val CH_ALERT = "call_alert"
    const val CH_NEARBY = "nearby_call"
    const val CH_RETURN = "return_guide"
    const val RETURN_ID = 30001
    const val SERVICE_NOTI_ID = 42
    private const val NEARBY_ID_BASE = 20000

    private var alertSeq = 1000

    fun ensureChannels(c: Context) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CH_SERVICE, "레이더 상시 실행", NotificationManager.IMPORTANCE_MIN).apply {
                description = "플로팅 바가 켜져 있는 동안 표시되는 알림"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERT, "콜 수신·공백 알림", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "500m 반경 콜 수신과 공백 스팟 알림"
                enableVibration(true)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_NEARBY, "근처 콜 포착", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "내 주변에서 다른 기사가 잡은 콜이 뜰 때 알려 줍니다 (음성 안내 없음)"
                enableVibration(true)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_RETURN, "복귀 교통편", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "운행을 마친 자리에서 가장 가까운 복귀 스팟·정류장·역을 알려 줍니다"
            }
        )
    }

    private fun pendingMain(c: Context): PendingIntent =
        PendingIntent.getActivity(
            c,
            0,
            Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    /**
     * 떠 있는 상단 콜 알림(`콜 수신·공백 알림`·`근처 콜 포착`)을 바로 지운다.
     * 알림을 끄는 순간 화면을 덮고 있던 팝업도 내려가게 하기 위해서다.
     * 복귀 교통편(`CH_RETURN`)·상시 실행(`CH_SERVICE`) 알림은 건드리지 않는다.
     */
    fun clearCallAlerts(c: Context) {
        try {
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            for (n in nm.activeNotifications) {
                val ch = n.notification.channelId
                if (ch == CH_ALERT || ch == CH_NEARBY) nm.cancel(n.id)
            }
        } catch (_: Exception) {
        }
    }

    fun serviceNotification(c: Context): Notification =
        Notification.Builder(c, CH_SERVICE)
            .setSmallIcon(R.drawable.ic_radar)
            .setContentTitle("AI 콜레이더 실행 중")
            .setContentText("500m 최근 수신 순서·공백 레이더가 켜져 있습니다")
            .setContentIntent(pendingMain(c))
            .setOngoing(true)
            .build()

    fun showCaptured(c: Context, r: CallRecord) {
        // 상단 콜 알림을 꾼 상태면 팝업을 띄우지 않는다 — 수신 콜 기록·전송은 그대로 한다(v1.0.20).
        if (!Prefs.callAlertsEnabled(c)) return
        ensureChannels(c)
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val netText = Money.text(r.app, r.netFare, r.isCash)
        val route = buildString {
            append(if (r.origin.isEmpty()) "출발지 확인 중" else r.origin)
            append(" → ")
            append(if (r.destination.isEmpty()) "도착지 확인 중" else r.destination)
        }
        val badges = if (r.badges.isEmpty()) "" else "\n" + r.badges.joinToString(" · ")
        val body = "$route\n" + r.appLabel() + " · " + r.typeLabel() +
            " · 실수령 " + netText +
            (if (r.isCash) " (현금 -20%)" else "") + badges
        val n = Notification.Builder(c, CH_ALERT)
            .setSmallIcon(R.drawable.ic_radar)
            .setContentTitle("🚨 " + typeWithCall(r.typeLabel()) + " · 실수령 " + netText)
            .setContentText(route)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(pendingMain(c))
            .setAutoCancel(true)
            .build()
        nm.notify(alertSeq++, n)
    }

    /** 등급 이름이 이미 `콜`로 끝나면(티맵콜) `콜`을 두 번 붙이지 않는다. */
    private fun typeWithCall(label: String): String = if (label.endsWith("콜")) label else label + " 콜"

    /**
     * 근처 다른 기사의 콜 알림 — 음성(TTS) 없이 일반 알림만 띄운다. 3줄 구성:
     *  1줄 `680m 근방 · 카카오T 프리미엄 콜 포착` (등급 글자만 색)
     *  2줄 `선릉역 2번출구 → 강남역 11번출구`
     *  3줄 `46,000원(현금) · 12:34`
     * 펼치면 3줄, 접힌 채로는 한 줄 요약(`경로 · 요금 · 시각`)을 보여 준다.
     */
    fun showNearby(c: Context, call: NearbyCall) {
        // 상단 콜 알림을 꾼 상태면 팝업을 띄우지 않는다 — 레이더·수집은 그대로 돈다(v1.0.20).
        if (!Prefs.callAlertsEnabled(c)) return
        ensureChannels(c)
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val color = CallTypeStyle.notificationColorInt(call.typeId)
        val route = call.route()
        val detail = call.detail()
        val bigText = if (detail.isEmpty()) route else route + "\n" + detail
        val summary = if (detail.isEmpty()) route else route + " · " + detail
        val builder = Notification.Builder(c, CH_NEARBY)
            .setSmallIcon(R.drawable.ic_radar)
            .setContentTitle(CallTypeSpans.notificationTitle(call))
            .setContentText(summary)
            .setStyle(Notification.BigTextStyle().bigText(bigText))
            .setColorized(false)
            .setContentIntent(pendingMain(c))
            .setAutoCancel(true)
        if (color != null) builder.setColor(color)
        nm.notify(NEARBY_ID_BASE + (call.fp.hashCode() and 0x0FFF), builder.build())
    }

    /**
     * 운행 완료 복귀 안내 — 가장 가까운 복귀 스팟과 근처 정류장/역.
     * 누르면 앱의 운행일지 '복귀 교통편' 카드가 펼쳐진다.
     */
    fun showReturn(c: Context, r: ReturnGuide.Result, nowMs: Long) {
        ensureChannels(c)
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val spot = r.nearest.firstOrNull()
        val title = if (spot == null) "🚌 복귀 안내" else "🚌 복귀 " + spot.name + " " + ReturnGuide.fmtM(r.nearestDistM)
        val lines = ArrayList<String>()
        spot?.let { lines.add("가까운 복귀 스팟 · " + it.name + " " + ReturnGuide.fmtM(r.nearestDistM) + " (도보 " + Math.round(r.nearestDistM / 70.0) + "분)") }
        r.nearestStation?.let { lines.add("🚇 " + it.name + " " + ReturnGuide.fmtM(it.distM)) }
        r.nearestStop?.let { lines.add("🚏 " + it.name + " " + ReturnGuide.fmtM(it.distM)) }
        val work = r.targets.firstOrNull()
        work?.let {
            lines.add(it.label + " · " + it.spot.name + " " + ReturnGuide.fmtM(it.distM))
        }
        val body = if (lines.isEmpty()) "정류장·역 정보를 찾지 못했습니다" else lines.joinToString("\n")
        val intent = Intent(c, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_RETURN)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pi = PendingIntent.getActivity(
            c, 7, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(c, CH_RETURN)
            .setSmallIcon(R.drawable.ic_radar)
            .setContentTitle(title)
            .setContentText(body.lineSequence().firstOrNull() ?: "")
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(RETURN_ID, n)
    }
}
