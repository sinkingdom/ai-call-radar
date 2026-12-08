package com.aicallradar.app.data

import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale

/**
 * 서버 `GET /api/recent-calls` 가 돌려준 "내 주변 다른 기기의 콜" 한 건.
 * 알림 문구는 [NearbyCallFormat] 이 만들고, 색·이모지는 [CallTypeStyle] 이 정한다.
 */
data class NearbyCall(
    val fp: String,
    val distanceM: Int,
    val callType: String,          // 한글 라벨: 제휴·저단가·일반·추천가·프리미엄·귀가지원
    val type: String,              // 내부 id: partner·low·normal·rec·vip·home
    val app: String,
    val origin: String,
    val destination: String,
    val fare: Int,
    val paymentType: String,       // "P" 또는 "현금"
    val spot: String,
    val ts: Long,
    val eventType: String          // seen · vanished
) {
    /** 화면·알림에 쓸 콜 종류 id — 서버가 id 를 비웠으면 한글 라벨로 되돌린다. */
    val typeId: String
        get() = if (CallType.order.any { it.id == type }) type else CallTypeStyle.idForLabel(callType)

    val callTypeLabel: String
        get() = callType.ifBlank { CallType.fromId(typeId).short }

    fun title(): String = NearbyCallFormat.title(distanceM, typeId, callTypeLabel)

    fun body(): String = NearbyCallFormat.body(origin, destination, fare, paymentType)

    companion object {
        fun fromJson(o: JSONObject?): NearbyCall? {
            if (o == null) return null
            val distance = o.optInt("distance_m", -1)
            if (distance < 0) return null
            val origin = o.optString("origin", "")
            val destination = o.optString("destination", "")
            val fare = o.optInt("fare", 0)
            var fp = o.optString("fp", "")
            if (fp.isBlank()) fp = "$origin|$destination|$fare"
            return NearbyCall(
                fp = fp,
                distanceM = distance,
                callType = o.optString("call_type", ""),
                type = o.optString("type", ""),
                app = o.optString("app", ""),
                origin = origin,
                destination = destination,
                fare = fare,
                paymentType = o.optString("payment_type", ""),
                spot = o.optString("spot", "unknown"),
                ts = o.optLong("ts", 0L),
                eventType = o.optString("event_type", "seen")
            )
        }

        /** 응답 본문(JSON) → 콜 목록. 깨진 응답은 빈 목록. */
        fun parseResponse(text: String?): List<NearbyCall> {
            if (text.isNullOrBlank()) return emptyList()
            val root = try {
                JSONObject(text)
            } catch (e: Exception) {
                return emptyList()
            }
            if (!root.optBoolean("ok", false)) return emptyList()
            val arr = root.optJSONArray("calls") ?: return emptyList()
            val out = ArrayList<NearbyCall>(arr.length())
            for (i in 0 until arr.length()) {
                fromJson(arr.optJSONObject(i))?.let { out.add(it) }
            }
            return out
        }
    }
}

/** 알림 문구 서식 — 순수 함수라 단위 테스트로 문구를 고정한다. */
object NearbyCallFormat {

    /** 10m 단위로 반올림한다(320m, 450m …). 50m 미만은 그대로. */
    fun roundedDistanceMeters(m: Int): Int = when {
        m <= 0 -> 0
        m < 50 -> m
        else -> ((m + 5) / 10) * 10
    }

    /** 제목: `🟡 320m 근방 · 프리미엄 콜 포착` */
    fun title(distanceM: Int, typeId: String, callTypeLabel: String = ""): String {
        val id = if (CallType.order.any { it.id == typeId }) typeId else CallTypeStyle.idForLabel(callTypeLabel)
        val label = callTypeLabel.ifBlank { CallType.fromId(id).short }
        return CallTypeStyle.emoji(id) + " " + roundedDistanceMeters(distanceM) + "m 근방 · " + label + " 콜 포착"
    }

    /** 요금: `45,000P` 또는 `38,000원(현금)` */
    fun fareText(fare: Int, paymentType: String): String {
        val won = NumberFormat.getNumberInstance(Locale.KOREA).format(fare)
        return if (paymentType == "현금") won + "원(현금)" else won + "P"
    }

    /** 본문: `역삼 → 판교 · 45,000P` */
    fun body(origin: String, destination: String, fare: Int, paymentType: String): String {
        val from = origin.ifBlank { "출발지 ?" }
        val to = destination.ifBlank { "도착지 ?" }
        return from + " → " + to + " · " + fareText(fare, paymentType)
    }
}
