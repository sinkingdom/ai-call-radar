package com.aicallradar.app.data

import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 서버 `GET /api/recent-calls` 가 돌려준 "내 주변 다른 기기의 콜" 한 건.
 * 알림 문구는 [NearbyCallFormat] 이 만들고, 색은 [CallTypeStyle] 이 정한다.
 */
data class NearbyCall(
    val fp: String,
    val distanceM: Int,
    val callType: String,          // 한글 라벨: 제휴·저단가·일반·추천가·프리미엄·귀가지원·티맵콜·법인
    val type: String,              // 내부 id: partner·low·normal·rec·vip·home·tmapcall·corp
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

    /** 콜 앱 표시명 — 카카오T · 티맵 · 콜마너 · 로지. 서버가 비웠으면 카카오T 로 둔다. */
    val appLabel: String
        get() = CallApp.fromId(app).label

    fun title(): String = NearbyCallFormat.title(distanceM, typeId, callTypeLabel, appLabel)

    /** 알림 2줄째 — `출발지 → 도착지` */
    fun route(): String = NearbyCallFormat.route(origin, destination)

    /** 알림 3줄째 — `28,000P · 12:34` (앱마다 단위가 다르다) */
    fun detail(): String = NearbyCallFormat.detail(fare, paymentType, ts, app = app)

    /** 펼쳤을 때 2~3줄째(두 줄) — `출발지 → 도착지` + `28,000P · 12:34` */
    fun body(): String = NearbyCallFormat.body(origin, destination, fare, paymentType, ts, app = app)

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

    /**
     * 거리 표기: `680m` · `1,000m`.
     *
     * 1,000m 미만은 쉼표 없이 그대로 쓴다 — 예전에 `680m` 가 `6,80m` 처럼 보이던 문제를 막으려고
     * 거리에는 소수점·로케일 서식을 쓰지 않고, 네 자리 이상일 때만 세 자리 쉼표를 넣는다.
     */
    fun distanceText(distanceM: Int): String {
        val m = roundedDistanceMeters(distanceM)
        return if (m >= 1000) String.format(Locale.KOREA, "%,d", m) + "m" else m.toString() + "m"
    }

    /**
     * 제목(1줄): `320m 근방 · 카카오T 프리미엄 콜 포착` · `320m 근방 · 티맵 티맵콜 포착`
     * 앱 이름과 등급이 들어가고, 등급명만 색이 입혀진다(점 이모지 없음).
     *
     * 등급 이름이 이미 `콜`로 끝나면 뒤의 ` 콜`을 겹치지 않게 붙인다 — `티맵 티맵콜 콜 포착`이 아니라
     * `티맵 티맵콜 포착`.
     */
    fun title(
        distanceM: Int,
        typeId: String,
        callTypeLabel: String = "",
        appLabel: String = ""
    ): String {
        val id = if (CallType.order.any { it.id == typeId }) typeId else CallTypeStyle.idForLabel(callTypeLabel)
        val label = callTypeLabel.ifBlank { CallType.fromId(id).short }
        val appName = appLabel.ifBlank { CallApp.KAKAO.label }
        val tail = if (label.endsWith("콜")) " 포착" else " 콜 포착"
        return distanceText(distanceM) + " 근방 · " + appName + " " + label + tail
    }

    /**
     * 요금: `45,000P`(카카오T·티맵) · `12,000원`(콜마너·로지) · `38,000원(현금)`.
     * 앱을 모르면 예전처럼 P 로 둔다.
     */
    fun fareText(fare: Int, paymentType: String, app: String = ""): String =
        if (paymentType == "현금") Money.cashText(fare) else Money.text(app, fare)

    /** 알림 2줄째: `역삼 → 판교` */
    fun route(origin: String, destination: String): String {
        val from = origin.ifBlank { "출발지 ?" }
        val to = destination.ifBlank { "도착지 ?" }
        return from + " → " + to
    }

    /** 시각: `12:34` (기기 시간대 기준). ts 가 없으면 빈 문자열. */
    fun timeText(ts: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        if (ts <= 0L) return ""
        return Instant.ofEpochMilli(ts).atZone(zone).format(TIME_FMT)
    }

    /** 알림 3줄째: `28,000P · 12:34` — 시각을 모르면 요금만. */
    fun detail(
        fare: Int,
        paymentType: String,
        ts: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        app: String = ""
    ): String {
        val time = timeText(ts, zone)
        val money = fareText(fare, paymentType, app)
        return if (time.isEmpty()) money else money + " · " + time
    }

    /** 펼친 알림 본문(2~3줄째): `역삼 → 판교` 줄바꿈 `45,000P · 12:34` */
    fun body(
        origin: String,
        destination: String,
        fare: Int,
        paymentType: String,
        ts: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        app: String = ""
    ): String = route(origin, destination) + "\n" + detail(fare, paymentType, ts, zone, app)

    private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.KOREA)
}
