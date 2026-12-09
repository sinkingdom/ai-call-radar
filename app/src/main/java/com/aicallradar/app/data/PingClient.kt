package com.aicallradar.app.data

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * 콜 1건을 서버로 보낸다.
 *
 * - 익명 집계용: `device, ts, app, type, net, spot, fp`
 * - 근처 콜 알림용 상세: `origin, destination, fare, payment_type, call_type, lat, lng, event_type, fingerprint`
 *
 * 상세 값은 서버가 메모리에 15분만 들고 있다 버린다(파일 저장 없음). 서버가 없거나 응답하지 않아도
 * 앱 동작에는 영향이 없다.
 */
object PingClient {
    private val pool = Executors.newSingleThreadExecutor { r ->
        Thread(r, "call-radar-ping").apply { isDaemon = true }
    }

    @Volatile
    var lastStatus: String = "대기"

    fun sendPing(
        c: Context,
        record: CallRecord,
        deviceId: String,
        eventType: String = "seen",
        lat: Double? = null,
        lng: Double? = null,
        tsMs: Long = record.receivedAt
    ) {
        val base = Prefs.serverUrl(c).trim().trimEnd('/')
        if (base.isEmpty()) {
            lastStatus = "서버 주소 없음 (로컬 저장만)"
            return
        }
        pool.execute {
            var conn: HttpURLConnection? = null
            try {
                val body = JSONObject()
                    .put("device", deviceId)
                    .put("device_id", deviceId)
                    .put("ts", tsMs)
                    .put("timestamp_ms", tsMs)
                    .put("app", record.app)
                    .put("type", record.type)
                    .put("call_type", CallType.fromId(record.type).labelFor(record.app))
                    .put("net", record.netFare)
                    .put("spot", record.zoneId)
                    .put("fp", record.fp)
                    .put("fingerprint", record.fp)
                    .put("origin", record.origin)
                    .put("destination", record.destination)
                    .put("fare", record.fare)
                    .put("payment_type", if (record.isCash) "현금" else "P")
                    .put("event_type", eventType)
                if (lat != null && lng != null) {
                    body.put("lat", lat).put("lng", lng)
                }
                conn = (URL("$base/api/call-ping").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 3000
                    readTimeout = 3000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                lastStatus = if (code in 200..299) "전송 OK ($code)" else "전송 실패 (HTTP $code)"
            } catch (e: Exception) {
                lastStatus = "전송 실패: ${e.javaClass.simpleName}"
                Log.w("PingClient", "ping failed", e)
            } finally {
                try {
                    conn?.disconnect()
                } catch (_: Exception) {
                }
            }
        }
    }
}
