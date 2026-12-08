package com.aicallradar.app.data

import org.json.JSONArray
import org.json.JSONObject

/** 콜 종류 — 화면 필터 순서와 동일하게 정의한다. */
enum class CallType(val id: String, val label: String, val short: String) {
    PARTNER("partner", "제휴(070)", "제휴"),
    LOW("low", "저단가(칼질)", "저단가"),
    NORMAL("normal", "일반", "일반"),
    REC("rec", "추천가", "추천가"),
    VIP("vip", "프리미엄", "프리미엄"),
    HOME("home", "귀가지원", "귀가지원");

    companion object {
        val order: List<CallType> = listOf(PARTNER, LOW, NORMAL, REC, VIP, HOME)

        fun fromId(id: String?): CallType = order.firstOrNull { it.id == id } ?: NORMAL
    }
}

/** 콜 앱 — 기사 앱 패키지는 사용자가 설정에서 바꿀 수 있다. */
enum class CallApp(val id: String, val label: String) {
    KAKAO("kakao", "카카오T"),
    TMAP("tmap", "티맵"),
    COLMA("colma", "콜마너"),
    LOGI("logi", "로지");

    companion object {
        fun fromId(id: String?): CallApp = values().firstOrNull { it.id == id } ?: KAKAO
    }
}

/** 접근성 서비스가 읽어 낸 콜 1건. */
data class CallRecord(
    val id: String,
    val receivedAt: Long,
    val eventAt: Long,
    val pkg: String,
    val app: String,
    val type: String,
    val origin: String,
    val destination: String,
    val fare: Int,
    val isCash: Boolean,
    val netFare: Int,
    val badges: List<String>,
    val fp: String,
    val zoneId: String,
    val raw: String
) {
    fun typeLabel(): String = CallType.fromId(type).label

    fun appLabel(): String = CallApp.fromId(app).label

    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("id", id)
        o.put("ts", receivedAt)
        o.put("eventTs", eventAt)
        o.put("pkg", pkg)
        o.put("app", app)
        o.put("type", type)
        o.put("origin", origin)
        o.put("destination", destination)
        o.put("fare", fare)
        o.put("cash", isCash)
        o.put("net", netFare)
        o.put("fp", fp)
        o.put("zone", zoneId)
        o.put("raw", raw)
        val arr = JSONArray()
        for (b in badges) arr.put(b)
        o.put("badges", arr)
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): CallRecord {
            val arr = o.optJSONArray("badges")
            val badges = ArrayList<String>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i, "")
                    if (v.isNotEmpty()) badges.add(v)
                }
            }
            return CallRecord(
                id = o.optString("id", ""),
                receivedAt = o.optLong("ts", 0L),
                eventAt = o.optLong("eventTs", 0L),
                pkg = o.optString("pkg", ""),
                app = o.optString("app", "kakao"),
                type = o.optString("type", "normal"),
                origin = o.optString("origin", ""),
                destination = o.optString("destination", ""),
                fare = o.optInt("fare", 0),
                isCash = o.optBoolean("cash", false),
                netFare = o.optInt("net", 0),
                badges = badges,
                fp = o.optString("fp", ""),
                zoneId = o.optString("zone", "unknown"),
                raw = o.optString("raw", "")
            )
        }
    }
}
