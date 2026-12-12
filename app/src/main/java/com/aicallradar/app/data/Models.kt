package com.aicallradar.app.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * 콜 종류 — 화면 필터 순서와 동일하게 정의한다.
 *
 * 앞의 여섯 개는 카카오T 등급이고, 뒤의 둘은 다른 기사 앱에서만 쓰는 등급이다.
 *  - `TMAPCALL` : 티맵 대리 콜 중 제휴(오픈콜)가 아닌 보통 티맵 콜
 *  - `CORP`     : 로지·콜마너의 법인 콜
 */
enum class CallType(val id: String, val label: String, val short: String) {
    PARTNER("partner", "제휴(070)", "제휴"),
    LOW("low", "저단가(칼질)", "저단가"),
    NORMAL("normal", "일반", "일반"),
    REC("rec", "추천가", "추천가"),
    VIP("vip", "프리미엄", "프리미엄"),
    HOME("home", "귀가지원", "귀가지원"),
    TMAPCALL("tmapcall", "티맵콜", "티맵콜"),
    CORP("corp", "법인", "법인");

    /** 앱 이름에 따라 달라지는 표시명 — 카카오T의 제휴만 070 번호를 곁들인다. */
    fun labelFor(appId: String?): String =
        if (this == PARTNER && CallApp.fromId(appId) != CallApp.KAKAO) "제휴" else label

    companion object {
        val order: List<CallType> = listOf(PARTNER, LOW, NORMAL, REC, VIP, HOME, TMAPCALL, CORP)

        /** 카카오T 등급 — 설정의 '받을 콜 등급' 필터가 적용되는 여섯 가지. */
        val KAKAO_GRADES: Set<String> = setOf(PARTNER.id, LOW.id, NORMAL.id, REC.id, VIP.id, HOME.id)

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

        /**
         * 패키지 이름으로 기사 앱을 가린다. 모르는 패키지면 null.
         *
         * 설치된 앱의 패키지 이름은 판올림에 따라 조금씩 늘어난다(콜마너 1·2·3, 로지D1·D2 …).
         * 그래서 정확한 이름 하나가 아니라 **기사용 앱 계열**로만 넓게 맞춘다 —
         * 같은 회사의 카카오톡·티맵 내비까지 감시하지 않도록 카카오톡과 내비 패키지는 뺐다.
         *
         * 카카오 대리는 앱이 갈라져 있다(v1.0.14 · 2026-12-10 실기기 확인):
         *  - `com.kakao.wheel.driver` : 카카오 T 대리 기사용(휠) — 대리 콜·운행일지의 실제 출처
         *  - `com.kakao.taxi.driver`  : 예전 카카오 T 드라이버
         *
         * 통합 앱 카카오 T 픽커(`com.kakaomobility.flexer`)는 퀵·배송 콜이 섞여 오므로
         * 감시하지 않는다(2026-12-10 사용자 지정: "우선은 대리기사만").
         */
        fun ofPackage(pkg: String?): CallApp? {
            val p = (pkg ?: "").lowercase()
            if (p.isEmpty()) return null
            return when {
                p == "com.kakao.wheel.driver" || p.startsWith("com.kakao.wheel.") -> KAKAO
                p == "com.kakao.taxi.driver" || p.startsWith("com.kakao.taxi.") -> KAKAO
                p.startsWith("com.tmapmobility.drive") || p.contains("tmapdriver") ||
                    p.contains("tmap.driver") -> TMAP
                p.contains("callmaner") || p.contains("colma") -> COLMA
                p.contains("logisoft") || p.startsWith("com.logi") || p.contains("roji") -> LOGI
                else -> null
            }
        }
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
    val raw: String,
    /** 콜 카드에 찍힌 `약 32분 운행` 의 분(分) — 없으면 null. */
    val etaMin: Int? = null,
    /** 콜이 뜬 순간의 내 좌표 — 귀가 콜 찾기 지도 핀(v1.0.35). 옛 기록은 null. */
    val lat: Double? = null,
    val lng: Double? = null
) {
    fun typeLabel(): String = CallType.fromId(type).labelFor(app)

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
        etaMin?.let { o.put("eta", it) }
        lat?.let { o.put("la", it) }
        lng?.let { o.put("ln", it) }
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
                raw = o.optString("raw", ""),
                etaMin = if (o.has("eta") && !o.isNull("eta")) o.optInt("eta").takeIf { it > 0 } else null,
                lat = if (o.has("la") && !o.isNull("la")) o.optDouble("la").takeIf { !it.isNaN() } else null,
                lng = if (o.has("ln") && !o.isNull("ln")) o.optDouble("ln").takeIf { !it.isNaN() } else null
            )
        }
    }
}
