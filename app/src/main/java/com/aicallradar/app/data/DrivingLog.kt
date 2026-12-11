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

    /** 수수료율을 화면에 짧게: `카카오T P 0% · 현금 20%` */
    const val SUMMARY = "카카오T P 0% · 현금 20%"
}

/**
 * 운행 근무일 계산 — 자정이 아니라 **오전 08:00** 에서 다음날 07:59 까지를 하루로 묶는다 (카카오와 동일).
 * 밤샘·새벽 운행이 같은 일지에 남게 하는 규칙이라, 경계값은 단위 테스트로 고정해 둔다.
 */
object ShiftClock {
    const val START_HOUR = 8
    const val START_MINUTE = 0

    private fun fmt(pattern: String, tz: TimeZone): SimpleDateFormat =
        SimpleDateFormat(pattern, Locale.KOREA).apply { timeZone = tz }

    /** [tsMs] 가 속한 근무일 키(`yyyy-MM-dd`). 07:59:59 까지는 전날, 08:00 부터는 그날. */
    fun shiftDate(tsMs: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val c = Calendar.getInstance(tz)
        c.timeInMillis = tsMs
        if (c.get(Calendar.HOUR_OF_DAY) < START_HOUR) {
            c.add(Calendar.DAY_OF_MONTH, -1)
        }
        return fmt("yyyy-MM-dd", tz).format(c.time)
    }

    /** 근무일 시작 시각(그날 08:00). */
    fun shiftStartMs(shiftDate: String, tz: TimeZone = TimeZone.getDefault()): Long {
        val f = fmt("yyyy-MM-dd HH:mm", tz)
        return try {
            f.parse("$shiftDate 08:00")?.time ?: 0L
        } catch (e: Exception) {
            0L
        }
    }

    /** 근무일 끝 시각(다음날 07:59:59.999). */
    fun shiftEndMs(shiftDate: String, tz: TimeZone = TimeZone.getDefault()): Long {
        val c = Calendar.getInstance(tz)
        c.timeInMillis = shiftStartMs(shiftDate, tz)
        c.add(Calendar.DAY_OF_MONTH, 1)
        return c.timeInMillis - 1L
    }

    /** 화면용: `12/08 08:00 ~ 12/09 07:59` */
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
        return md.format(date) + " 08:00 ~ " + md.format(next) + " 07:59"
    }

    /** `yyyy-MM-dd` → `yyyy-MM` */
    fun monthKey(dateKey: String): String = if (dateKey.length >= 7) dateKey.substring(0, 7) else dateKey

    /** 근무일 키를 하루(또는 여러 날) 움직인다 — '어제 같은 시각' 비교에 쓴다. */
    fun addDays(dateKey: String, delta: Int, tz: TimeZone = TimeZone.getDefault()): String {
        val f = fmt("yyyy-MM-dd", tz)
        val date = try {
            f.parse(dateKey)
        } catch (e: Exception) {
            null
        } ?: return dateKey
        val c = Calendar.getInstance(tz)
        c.time = date
        c.add(Calendar.DAY_OF_MONTH, delta)
        return f.format(c.time)
    }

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
 *
 * 시간은 3단계로 남는다 — [acceptedAt] 이 배정(잡은) 시각, [startedAt] 이 운행 시작,
 * [completedAt] 이 운행 완료. 0 은 '아직 모른다'는 뜻이고, 옛 기록(새 필드 없음)도 그대로 읽힌다.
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
    val fp: String = "",
    /** 운행 시작(고객 탑승) 시각. 0 이면 모름. */
    val startedAt: Long = 0L,
    /** 운행 완료(정산) 시각. 0 이면 모름. */
    val completedAt: Long = 0L,
    /** 직전 콜 완료 → 이번 콜 배정까지 대기(분). null 이면 계산하지 않음. */
    val waitMin: Int? = null,
    /** 배정 → 운행 시작 이동 거리(m). */
    val pickupDistM: Int? = null,
    /** 운행 시작 → 완료 주행 거리(km). */
    val rideDistKm: Double? = null,
    /** 직전 콜 완료 지점 → 이번 배정 지점 자리이동(km). */
    val idleDistKm: Double? = null,
    /** 콜 등급 id(CallType) — 일반 normal · 제휴 partner · 추천가 rec · 프리미엄 vip · 저단가 low · 귀가지원 home · 법인 corp · 티맵콜 tmapcall */
    val grade: String = "",
    /** 배정(픽업) 지점 좌표. */
    val lat: Double? = null,
    val lng: Double? = null
) {
    val commission: Int get() = (fare * commissionPct / 100.0).roundToInt()

    val shiftDate: String get() = ShiftClock.shiftDate(acceptedAt)

    /** 배정 후 이동(분) = 운행 시작 − 배정. */
    val moveMin: Int?
        get() = minuteGap(acceptedAt, startedAt)

    /** 운행(분) = 완료 − 운행 시작. */
    val rideMin: Int?
        get() = minuteGap(startedAt, completedAt)

    /**
     * 실제로 달린 운행 시간(분) — 운행 시작·완료가 **둘 다** 있고 완료가 시작보다 뒤일 때만 값이 있다.
     *
     * 화면의 `운행` 칸은 [rideMin] 이 null 이면 `—` 로 보이는데, 한쪽 시각만 찍혔거나
     * 완료가 시작보다 앞선 0분 운행도 `—` 다. 그런 줄은 실제 운행으로 볼 수 없으므로
     * 가짜 줄 판정([RideMerge.isOfferFakeRow])에서 운행 시간이 **없는** 줄로 다룬다(v1.0.31).
     */
    fun durationMin(): Int? =
        if (startedAt > 0L && completedAt > startedAt) ((completedAt - startedAt) / 60_000L).toInt() else null

    /** 총소요(분) = 완료 − 배정. */
    val totalMin: Int?
        get() = minuteGap(acceptedAt, completedAt)

    /** 이 콜이 끝난(또는 지금까지 이어진) 시각 — 다음 콜 대기 계산의 시작점. */
    val endAt: Long
        get() = when {
            completedAt > 0L -> completedAt
            startedAt > 0L -> startedAt
            else -> acceptedAt
        }

    fun gradeLabel(): String = if (grade.isBlank()) "" else CallType.fromId(grade).labelFor(app)

    private fun minuteGap(from: Long, to: Long): Int? =
        if (from > 0L && to > 0L && to >= from) ((to - from) / 60_000L).toInt() else null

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
        // 새 필드는 '알 때만' 쓴다 — 옛 버전이 읽어도 모르는 키는 무시하고, 옛 기록은 그대로 읽힌다.
        if (startedAt > 0L) o.put("started", startedAt)
        if (completedAt > 0L) o.put("completed", completedAt)
        waitMin?.let { o.put("wait", it) }
        pickupDistM?.let { o.put("pickup_m", it) }
        rideDistKm?.let { o.put("ride_km", it) }
        idleDistKm?.let { o.put("idle_km", it) }
        if (grade.isNotBlank()) o.put("grade", grade)
        lat?.let { o.put("lat", it) }
        lng?.let { o.put("lng", it) }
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
            fp = o.optString("fp", ""),
            startedAt = o.optLong("started", 0L),
            completedAt = o.optLong("completed", 0L),
            waitMin = optNullableInt(o, "wait"),
            pickupDistM = optNullableInt(o, "pickup_m"),
            rideDistKm = if (o.has("ride_km") && !o.isNull("ride_km")) o.optDouble("ride_km") else null,
            idleDistKm = if (o.has("idle_km") && !o.isNull("idle_km")) o.optDouble("idle_km") else null,
            grade = o.optString("grade", ""),
            lat = if (o.has("lat") && !o.isNull("lat")) o.optDouble("lat") else null,
            lng = if (o.has("lng") && !o.isNull("lng")) o.optDouble("lng") else null
        )

        private fun optNullableInt(o: JSONObject, key: String): Int? =
            if (o.has(key) && !o.isNull(key)) o.optInt(key) else null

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

/**
 * 한 근무일의 시간·거리 요약 — 콜 N건 · 총 근무 · 운행 · 대기 · 시간당 수익 · 거리.
 *
 * 배정시각 → 운행시작 → 완료가 남은 콜은 그대로 쓰고, 남지 않은 콜은 배정→다음 배정 사이로
 * 대기 시간을 메꿈다(옛 기록도 표에서 대기가 보이게).
 */
data class ShiftStats(
    val count: Int = 0,
    val fare: Int = 0,
    val net: Int = 0,
    val workMin: Int = 0,
    val waitMin: Int = 0,
    val moveMin: Int = 0,
    val rideMin: Int = 0,
    val totalMin: Int = 0,
    val rideKm: Double = 0.0,
    val pickupKm: Double = 0.0,
    val idleKm: Double = 0.0,
    val perHour: Int = 0,
    val excludedCount: Int = 0
) {
    companion object {
        val EMPTY = ShiftStats()

        /** @param nowMs 아직 끝나지 않은 마지막 콜의 근무시간을 재는 기준 시각. */
        fun of(entries: List<RideEntry>, nowMs: Long = System.currentTimeMillis()): ShiftStats {
            val rides = entries.filter { !it.excluded }.sortedBy { it.acceptedAt }
            if (rides.isEmpty()) return ShiftStats(excludedCount = entries.count { it.excluded })

            val totals = RideTotals.of(entries)
            var wait = 0
            var move = 0
            var ride = 0
            var total = 0
            var pickup = 0.0
            var rideKm = 0.0
            var idle = 0.0

            rides.forEachIndexed { i, e ->
                e.moveMin?.let { move += it }
                e.rideMin?.let { ride += it }
                e.totalMin?.let { total += it }
                pickup += (e.pickupDistM ?: 0) / 1000.0
                rideKm += e.rideDistKm ?: 0.0
                idle += e.idleDistKm ?: 0.0

                val explicit = e.waitMin
                if (explicit != null) {
                    wait += explicit.coerceAtLeast(0)
                } else if (i > 0) {
                    val prevEnd = rides[i - 1].endAt
                    val gap = ((e.acceptedAt - prevEnd) / 60_000L).toInt()
                    if (gap in 0..600) wait += gap
                }
            }

            val first = rides.first().acceptedAt
            val last = rides.last()
            val end = if (last.completedAt > 0L) last.completedAt else maxOf(nowMs, last.acceptedAt)
            val work = if (end > first) ((end - first) / 60_000L).toInt() else 0

            return ShiftStats(
                count = totals.count,
                fare = totals.fare,
                net = totals.net,
                workMin = work,
                waitMin = wait,
                moveMin = move,
                rideMin = ride,
                totalMin = total,
                rideKm = rideKm,
                pickupKm = pickup,
                idleKm = idle,
                perHour = if (work > 0) (totals.net * 60.0 / work).roundToInt() else 0,
                excludedCount = totals.excludedCount
            )
        }
    }
}

/** 어제(직전 근무일) '같은 시각까지'의 순수익 — 오늘과 견줄 때 쓴다. */
object ShiftCompare {

    /**
     * @param previous 직전 근무일의 운행들
     * @param previousShiftDate 직전 근무일 키(yyyy-MM-dd)
     * @param elapsedMin 오늘 근무 시작(08:00)으로부터 지난 분
     */
    fun netUntil(
        previous: List<RideEntry>,
        previousShiftDate: String,
        elapsedMin: Int
    ): Int {
        val start = ShiftClock.shiftStartMs(previousShiftDate)
        if (start <= 0L) return 0
        val limit = start + elapsedMin.coerceAtLeast(0) * 60_000L
        return previous.filter { !it.excluded && it.acceptedAt in start..limit }.sumOf { it.net }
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
