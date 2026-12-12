package com.aicallradar.app

import android.content.Context
import android.webkit.JavascriptInterface
import com.aicallradar.app.data.CallLogStore
import com.aicallradar.app.data.Homebound
import org.json.JSONObject
import java.time.LocalDate

/**
 * 📊 구역 분석 웹뷰(8082 `?view=analysis`)와 **기기 기록**을 잇는 다리 (v1.0.35).
 *
 * 서버에 못 닿을 때 페이지가 `AICallRadarNative.homebound(...)` 를 불러, 기기에 쌓인 최근 30일
 * 수신 콜로 `🏠 귀가 콜 찾기`를 그린다. 서버가 살아 있으면 페이지는 서버 API 를 먼저 쓴다.
 *
 * 앱 안 웹뷰(우리 서버 페이지)에만 붙는다 — 서버·앱 모두 밖으로 나가는 값은 없다.
 */
class HomeboundBridge(private val context: Context) {

    /**
     * `{"dest":"오산","from":"2026-12-06","to":"2026-12-12"}` → 집계 JSON 문자열.
     *
     * 페이지가 JSON.stringify 로 보내므로 문자열 하나를 받는다(웹뷰 인터페이스는 원시값만 넘긴다).
     * 날짜가 없거나 형식이 틀리면 오늘 근무일 하나로 본다.
     */
    @JavascriptInterface
    fun homebound(request: String?): String {
        return try {
            val req = if (request.isNullOrBlank()) JSONObject() else JSONObject(request)
            val dest = req.optString("dest", "").trim()
            val today = Homebound.shiftDate(System.currentTimeMillis())
            val from = validDate(req.optString("from", "")) ?: today
            val to = validDate(req.optString("to", "")) ?: from
            val lo = minOf(from, to)
            val hi = maxOf(from, to)
            val records = CallLogStore.recent(context, 6000)
            Homebound.analyze(records, dest, lo, hi).toString()
        } catch (e: Exception) {
            JSONObject().put("ok", false)
                .put("reason", "bridge_failed")
                .put("note", "기기 기록을 읽지 못했습니다")
                .toString()
        }
    }

    private fun validDate(text: String?): String? {
        val t = text?.trim().orEmpty()
        if (t.length != 10) return null
        return try {
            LocalDate.parse(t).toString()
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        /** 웹뷰에 붙이는 이름 — 페이지가 `window.AICallRadarNative.homebound(...)` 로 부른다. */
        const val NAME = "AICallRadarNative"
    }
}
