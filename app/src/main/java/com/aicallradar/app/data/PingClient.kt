package com.aicallradar.app.data

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * 익명 스팟·시각 핑만 서버로 보낸다. 출발지/도착지 원문은 보내지 않는다.
 * 서버가 없거나 응답하지 않아도 앱 동작에는 영향이 없다.
 */
object PingClient {
    private val pool = Executors.newSingleThreadExecutor { r ->
        Thread(r, "call-radar-ping").apply { isDaemon = true }
    }

    @Volatile
    var lastStatus: String = "대기"

    fun sendPing(c: Context, record: CallRecord, deviceId: String) {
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
                    .put("ts", record.receivedAt)
                    .put("app", record.app)
                    .put("type", record.type)
                    .put("net", record.netFare)
                    .put("spot", record.zoneId)
                    .put("fp", record.fp)
                    .toString()
                conn = (URL("$base/api/call-ping").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 3000
                    readTimeout = 3000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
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
