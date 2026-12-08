package com.aicallradar.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/** 결제 방식 — 카카오 P(선결제) 또는 현금. */
object RidePayment {
    const val PREPAID = "P"
    const val CASH = "현금"

    fun label(payment: String): String = if (payment == CASH) "현금" else "P"
}

/**
 * 기본 수수료율 (%). 사용자가 정한 표 그대로.
 *
 * - 카카오T P(선결제·카드) 0% · 카카오T 현금 20%
 * - 티맵 P 0%
 * - 로지·콜마너 20%
 *
 * 건당 보험료는 앱 설정에서 사용자가 직접 넣는다(기본 0원).
 */
object RideRules {
    const val KAKAO_PREPAID_PCT = 0
    const val KAKAO_CASH_PCT = 20
    const val TMAP_PREPAID_PCT = 0
    const val COLMA_PCT = 20
    const val LOGI_PCT = 20

    fun commissionPct(app: String, payment: String): Int {
        val cash = payment == RidePayment.CASH
        return when (app) {
            CallApp.KAKAO.id -> if (cash) KAKAO_CASH_PCT else KAKAO_PREPAID_PCT
            CallApp.TMAP.id -> if (cash) KAKAO_CASH_PCT else TMAP_PREPAID_PCT
            CallApp.COLMA.id -> COLMA_PCT
            CallApp.LOGI.id -> LOGI_PCT
            else -> if (cash) KAKAO_CASH_PCT else 0
        }
    }

    /** 수수료율을 화면에 짧게: `카카오T 0% · 현금 20% · 로지/콜마너 20%` */
    const val SUMMARY = "카카오T P 0% · 현금 20% · 티맵 P 0% · 로지·콜마너 20%"
}

/**
 * 운행 근무일 계산 — 자정이 아니라 **낮 12시**에서 다음날 11:59 까지를 하루로 묶는다.
 * 밤샘·새벽 운행이 같은 일지에 남게 하는 규칙이라, 경계값은 단위 테스트로 고정해 둔다.
 */
object ShiftClock {
    const val START_HOUR = 12
    const val START_MINUTE = 0

    private fun fmt(pattern: String, tz: TimeZone): SimpleDateFormat =
        SimpleDateFormat(pattern, Locale.KOREA).apply { timeZone = tz }

    /** [tsMs] 가 속한 근무일 키(`yyyy-MM-dd`). 11:59:59 까지는 전날, 12:00 부터는 그날. */
    fun shiftDate(tsMs: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val c = Calendar.getInstance(tz)
        c.timeInMillis = tsMs
        if (c.get(Calendar.HOUR_OF_DAY) < START_HOUR) {
            c.add(Calendar.DAY_OF_MONTH, -1)
        }
        return fmt("yyyy-MM-dd", tz).format(c.time)
    }

    /** 근무일 시작 시각(그날 12:00). */
    fun shiftStartMs(shiftDate: String, tz: TimeZone = TimeZone.getDefault()): Long {
        val f = fmt("yyyy-MM-dd HH:mm", tz)
        return try {
            f.parse("$shiftDate 12:00")?.time ?: 0L
        } catch (e: Exception) {
            0L
        }
    }

    /** 근무일 끝 시각(다음날 11:59:59.999). */
    fun shiftEndMs(shiftDate: String, tz: TimeZone = TimeZone.getDefault()): Long {
        val c = Calendar.getInstance(tz)
        c.timeInMillis = shiftStartMs(shiftDate, tz)
        c.add(Calendar.DAY_OF_MONTH, 1)
        return c.timeInMillis - 1L
    }

    /** 화면용: `12/08 12:00 ~ 12/09 11:59` */
    fun label(shiftDate: String, tz: TimeZone = TimeZone.getDefault()): String {
        val f = fmt("yyyy-MM-dd", tz)
        val date = try {
            f.parse(shiftDate)
        } catch (e: Exception) {
            null
        } ?: return shiftDate
        val next = Calendar.getInstance(tz).apply {
            time = date
            add(Calendar.DAY_OF_MONTH, 1)
        }.time
        val md = fmt("MM/dd", tz)
        return md.format(date) + " 12:00 ~ " + md.format(next) + " 11:59"
    }

    /** `yyyy-MM-dd` → `yyyy-MM` */
    fun monthKey(dateKey: String): String = if (dateKey.length >= 7) dateKey.substring(0, 7) else dateKey

    /** `2026-12` 의 일 수 */
    fun daysInMonth(monthKey: String): Int {
        val parts = monthKey.split("-")
        if (parts.size < 2) return 30
        val year = parts[0].toIntOrNull() ?: return 30
        val month = parts[1].toIntOrNull() ?: return 30
        return when (month) {
            1, 3, 5, 7, 8, 10, 12 -> 31
            4, 6, 9, 11 -> 30
            2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
            else -> 30
        }
    }

    /** 달력 칸 배치용 — 그 달 1일의 요일(0=일요일). */
    fun firstWeekday(monthKey: String, tz: TimeZone = TimeZone.getDefault()): Int {
        val f = fmt("yyyy-MM-dd", tz)
        val date = try {
            f.parse("$monthKey-01")
        } catch (e: Exception) {
            null
        } ?: return 0
        val c = Calendar.getInstance(tz)
        c.time = date
        return c.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY
    }

    /** `2026-12` → `2026년 12월` */
    fun monthLabel(monthKey: String): String {
        val parts = monthKey.split("-")
        if (parts.size < 2) return monthKey
        val m = parts[1].toIntOrNull() ?: return monthKey
        return parts[0] + "년 " + m + "월"
    }

    /** `yyyy-MM` 을 한 달 이동. */
    fun addMonth(monthKey: String, delta: Int): String {
        val parts = monthKey.split("-")
        val year = parts.getOrNull(0)?.toIntOrNull() ?: return monthKey
        val month = parts.getOrNull(1)?.toIntOrNull() ?: return monthKey
        val c = Calendar.getInstance()
        c.clear()
        c.set(year, month - 1, 1)
        c.add(Calendar.MONTH, delta)
        return String.format(Locale.KOREA, "%04d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1)
    }
}

/**
 * 운행일지 한 건(콜 하나). 요금에서 수수료·보험료·교통비를 빼고 팁·경유비를 더한 값이 **진짜 순수익**.
 */
data class RideEntry(
    val id: String,
    val acceptedAt: Long,
    val app: String,
    val origin: String,
    val destination: String,
    val fare: Int,
    val payment: String = RidePayment.PREPAID,
    val commissionPct: Int = 0,
    val insurance: Int = 0,
    val tip: Int = 0,
    val stopover: Int = 0,
    val transit: Int = 0,
    val transitKind: String = "",
    val memo: String = "",
    val excluded: Boolean = false,
    val auto: Boolean = true,
    val fp: String = ""
) {
    val commission: Int get() = (fare * commissionPct / 100.0).roundToInt()

    val shiftDate: String get() = ShiftClock.shiftDate(acceptedAt)

    /** 진짜 순수익. 배정취소·중복으로 제외한 건은 0원. */
    val net: Int
        get() = if (excluded) 0 else fare - commission - insurance - transit + tip + stopover

    fun appLabel(): String = CallApp.fromId(app).label

    fun paymentLabel(): String = RidePayment.label(payment)

    /** 목록 한 줄: `18:20 · 카카오T · P` */
    fun routeLabel(): String {
        val from = origin.ifBlank { "출발지 ?" }
        val to = destination.ifBlank { "도착지 ?" }
        return "$from → $to"
    }

    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("id", id)
        o.put("ts", acceptedAt)
        o.put("app", app)
        o.put("origin", origin)
        o.put("destination", destination)
        o.put("fare", fare)
        o.put("payment", payment)
        o.put("pct", commissionPct)
        o.put("insurance", insurance)
        o.put("tip", tip)
        o.put("stopover", stopover)
        o.put("transit", transit)
        o.put("transitKind", transitKind)
        o.put("memo", memo)
        o.put("excluded", excluded)
        o.put("auto", auto)
        o.put("fp", fp)
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): RideEntry = RideEntry(
            id = o.optString("id", ""),
            acceptedAt = o.optLong("ts", 0L),
            app = o.optString("app", CallApp.KAKAO.id),
            origin = o.optString("origin", ""),
            destination = o.optString("destination", ""),
            fare = o.optInt("fare", 0),
            payment = o.optString("payment", RidePayment.PREPAID),
            commissionPct = o.optInt("pct", 0),
            insurance = o.optInt("insurance", 0),
            tip = o.optInt("tip", 0),
            stopover = o.optInt("stopover", 0),
            transit = o.optInt("transit", 0),
            transitKind = o.optString("transitKind", ""),
            memo = o.optString("memo", ""),
            excluded = o.optBoolean("excluded", false),
            auto = o.optBoolean("auto", true),
            fp = o.optString("fp", "")
        )

        fun badgesJson(badges: List<String>): JSONArray {
            val arr = JSONArray()
            for (b in badges) arr.put(b)
            return arr
        }
    }
}

/** 한 근무일(또는 한 달) 합계. */
data class RideTotals(
    val count: Int = 0,
    val fare: Int = 0,
    val commission: Int = 0,
    val insurance: Int = 0,
    val tip: Int = 0,
    val stopover: Int = 0,
    val transit: Int = 0,
    val net: Int = 0,
    val excludedCount: Int = 0
) {
    companion object {
        val EMPTY = RideTotals()

        fun of(entries: List<RideEntry>): RideTotals {
            var count = 0
            var fare = 0
            var commission = 0
            var insurance = 0
            var tip = 0
            var stopover = 0
            var transit = 0
            var net = 0
            var excluded = 0
            for (e in entries) {
                if (e.excluded) {
                    excluded++
                    continue
                }
                count++
                fare += e.fare
                commission += e.commission
                insurance += e.insurance
                tip += e.tip
                stopover += e.stopover
                transit += e.transit
                net += e.net
            }
            return RideTotals(count, fare, commission, insurance, tip, stopover, transit, net, excluded)
        }
    }
}

/** 앱별 비교 한 줄. */
data class AppTotal(
    val app: String,
    val count: Int,
    val fare: Int,
    val net: Int
) {
    fun label(): String = CallApp.fromId(app).label

    companion object {
        fun of(entries: List<RideEntry>): List<AppTotal> =
            CallApp.values().map { app ->
                val rows = entries.filter { it.app == app.id && !it.excluded }
                AppTotal(
                    app = app.id,
                    count = rows.size,
                    fare = rows.sumOf { it.fare },
                    net = rows.sumOf { it.net }
                )
            }
    }
}
