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
 * - 근처 콜 알림용 동네 단위: `origin(구·동), destination(구·동), fare, payment_type, call_type, lat, lng, event_type`
 *
 * **출발지·도착지 상세 주소 원문은 보내지 않는다** — 승객 주소가 그대로 서버·다른 기사에게 가면
 * 개인정보 처리방침과 어긋나기 때문이다. 대신 [coarsePlace] 로 구·동 이름만 남겨 보낸다
 * (예: `서울 강남구 대치동 123-4` → `강남구 대치동`). 주소를 못 읽으면 내 500m 스팟 이름만 쓴다.
 * 같은 콜을 가리는 값은 지문(`fp` = 주소·요금·등급의 해시)이며, 원문은 서버로 가지 않는다.
 *
 * 서버가 없거나 응답하지 않아도 앱 동작에는 영향이 없다.
 */
object PingClient {
    private val pool = Executors.newSingleThreadExecutor { r ->
        Thread(r, "call-radar-ping").apply { isDaemon = true }
    }

    @Volatile
    var lastStatus: String = "대기"

    /**
     * 주소 한 줄 → 구·동 단위 이름. 읽을 수 없으면 스팟 이름(`강남역 인근`), 그것도 없으면 빈 문자열.
     * 상세 번지·도로명은 남기지 않는다.
     */
    fun coarsePlace(raw: String, zoneId: String? = null): String {
        val dong = DongLabel.parse(raw)
        if (!dong.isNullOrBlank() && isCoarseEnough(dong)) return dong
        val zone = ZoneCatalog.byId(zoneId)?.name
        return if (!zone.isNullOrBlank()) zone + " 인근" else ""
    }

    /**
     * 구·동으로 볼 만한 이름인지. `한티역 1번 출구` 처럼 '출구'가 '구'로 읽히는 것을 걸러 낸다
     * (동·읍·면으로 끝나거나, 석 자 이상인 구·군·시 이름만 인정).
     */
    private fun isCoarseEnough(label: String): Boolean {
        if (DongLabel.hasDong(label)) return true
        val last = label.split(Regex("\\s+")).lastOrNull() ?: return false
        return last.length >= 3 && (last.endsWith("구") || last.endsWith("군") || last.endsWith("시"))
    }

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
                    // 구·동 단위만 — 상세 주소 원문은 보내지 않는다.
                    .put("origin", coarsePlace(record.origin, record.zoneId))
                    .put("destination", coarsePlace(record.destination, null))
                    .put("fare", record.fare)
                    .put("payment_type", if (record.isCash) "현금" else "P")
                    .put("event_type", eventType)
                    .apply { record.etaMin?.let { put("eta", it) } }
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
