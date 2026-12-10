package com.aicallradar.app.data

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * 운행일지를 기기에 JSON Lines 로 쌓는다 (`driving_log.jsonl`). 최신이 앞.
 *
 * 같은 콜의 배정 화면이 여러 번 다시 그려져도(fp 가 같으면) [DEDUPE_WINDOW_MS] 안에서는 한 건만 남긴다.
 * 파일은 기기 안에만 있고 서버로 보내지 않는다.
 */
object DrivingLogRepository {
    private const val FILE_NAME = "driving_log.jsonl"
    private const val MAX_KEEP = 4000

    /** 같은 콜이 재수신·재표시돼도 한 번만 기록하는 시간 창. */
    const val DEDUPE_WINDOW_MS = 120L * 60L * 1000L

    /**
     * 지문(`fp`)이 달라져도 같은 콜로 보는 시간 창 (v1.0.20).
     *
     * 배정 화면이 다시 그려지며 주소 표기·요금 표기가 바뀌면 `fp` 가 새로 나온다. 그때 앞 콜이
     * 끝난 것으로 오판해 두 번째 줄을 넣던 것을, 앱·출발지·도착지·요금이 같은 콜이면 이 창 안에서는
     * 한 줄로 막는다([RideDedupe]). 짧은 콜 두 건이 같은 동네·같은 요금으로 이어질 수 있어 10분으로 둔다.
     */
    const val SAME_CALL_WINDOW_MS = 10L * 60L * 1000L

    private val lock = Any()
    private var cache: MutableList<RideEntry>? = null

    /** 파일이 바뀔 때마다 올라간다 — 화면이 다시 그릴 필요가 있는지 판단하는 데 쓴다. */
    @Volatile
    var version: Long = 0L
        private set

    private fun file(c: Context): File = File(c.filesDir, FILE_NAME)

    private fun loadLocked(c: Context) {
        if (cache != null) return
        val list = ArrayList<RideEntry>()
        val f = file(c)
        if (f.exists()) {
            try {
                f.forEachLine { line ->
                    if (line.isNotBlank()) {
                        try {
                            list.add(RideEntry.fromJson(JSONObject(line)))
                        } catch (_: Exception) {
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        list.sortByDescending { it.acceptedAt }
        cache = list
        version++
    }

    private fun ensure(c: Context): MutableList<RideEntry> {
        loadLocked(c)
        return cache ?: ArrayList()
    }

    fun entries(c: Context): List<RideEntry> = synchronized(lock) { ArrayList(ensure(c)) }

    fun recent(c: Context, limit: Int = 200): List<RideEntry> =
        synchronized(lock) { ensure(c).take(limit) }

    fun byShift(c: Context, shiftDate: String): List<RideEntry> =
        synchronized(lock) { ensure(c).filter { it.shiftDate == shiftDate } }

    fun byMonth(c: Context, monthKey: String): List<RideEntry> =
        synchronized(lock) { ensure(c).filter { ShiftClock.monthKey(it.shiftDate) == monthKey } }

    fun find(c: Context, id: String): RideEntry? =
        synchronized(lock) { ensure(c).firstOrNull { it.id == id } }

    /** 이미 같은 콜(fp 또는 같은 배정 화면)이 창 안에 있으면 false. 새로 넣었으면 true. */
    fun appendIfNew(c: Context, entry: RideEntry, windowMs: Long = DEDUPE_WINDOW_MS): Boolean {
        if (entry.fare <= 0 && entry.origin.isBlank() && entry.destination.isBlank()) return false
        synchronized(lock) {
            val list = ensure(c)
            if (entry.fp.isNotBlank()) {
                val dup = list.any {
                    it.fp == entry.fp && Math.abs(it.acceptedAt - entry.acceptedAt) <= windowMs
                }
                if (dup) return false
            }
            // 지문이 달라도 같은 콜이면 넣지 않는다 — 화면이 다시 그려진 같은 콜의 두 번째 줄을 막는다.
            if (list.any { sameCallRow(it, entry) }) return false
            list.add(0, entry)
            list.sortByDescending { it.acceptedAt }
            try {
                file(c).appendText(entry.toJson().toString() + "\n")
            } catch (_: Exception) {
            }
            if (list.size > MAX_KEEP) {
                while (list.size > MAX_KEEP) list.removeAt(list.size - 1)
                rewrite(c, list)
            }
            version++
            return true
        }
    }

    /** 팁·경유비·교통비 수정, 제외(배정취소) 표시. */
    fun update(c: Context, entry: RideEntry): Boolean {
        synchronized(lock) {
            val list = ensure(c)
            val index = list.indexOfFirst { it.id == entry.id }
            if (index < 0) return false
            list[index] = entry
            rewrite(c, list)
            version++
            return true
        }
    }

    fun delete(c: Context, id: String): Boolean {
        synchronized(lock) {
            val list = ensure(c)
            val removed = list.removeAll { it.id == id }
            if (removed) {
                rewrite(c, list)
                version++
            }
            return removed
        }
    }

    /**
     * 이미 쌓인 줄과 같은 콜인가 — 자동 기록끼리만 본다(손으로 넣은 줄은 급지 않는다).
     * 같은 앱·같은 배정 화면·짧은 창([SAME_CALL_WINDOW_MS])일 때만 같은 콜로 본다.
     */
    private fun sameCallRow(old: RideEntry, fresh: RideEntry): Boolean {
        if (old.id == fresh.id) return false
        if (!old.auto || !fresh.auto) return false
        if (old.excluded || fresh.excluded) return false
        if (Math.abs(old.acceptedAt - fresh.acceptedAt) > SAME_CALL_WINDOW_MS) return false
        return RideDedupe.sameCall(RideDedupe.RideScreen.of(old), RideDedupe.RideScreen.of(fresh))
    }

    /**
     * 이미 쌓인 운행일지에서 **같은 콜이 두 줄로 남은 것**을 한 건으로 합친다 (v1.0.20, 한 번만).
     *
     * 배정·도착알림 화면이 다시 그려질 때마다 지문이 달라져 두 번째 줄이 생겼다. 앱을 업데이트해도
     * 지난 기록은 그대로 남으므로, 기기 안 파일을 한 번 훑어 짧은 간격(5분)으로 연달은 같은 콜
     * (앱·요금·주소가 같은 줄)을 병합한다. 손으로 넣은 줄(`auto=false`)과 제외 표시한 줄은 건드리지 않고,
     * 운행 시작·완료 시각과 더 자세히 읽힌 주소는 남긴다.
     *
     * @return 합쳐 없앤 줄 수
     */
    fun migrateDuplicates(c: Context): Int {
        synchronized(lock) {
            val list = ensure(c)
            if (list.size < 2) return 0
            val asc = list.sortedBy { it.acceptedAt }
            val out = ArrayList<RideEntry>(asc.size)
            var removed = 0
            for (row in asc) {
                val last = out.lastOrNull()
                if (last != null &&
                    Math.abs(row.acceptedAt - last.acceptedAt) <= MIGRATE_WINDOW_MS &&
                    sameCallRow(last, row)
                ) {
                    out[out.size - 1] = mergeRide(last, row)
                    removed++
                } else {
                    out.add(row)
                }
            }
            if (removed == 0) return 0
            out.sortByDescending { it.acceptedAt }
            list.clear()
            list.addAll(out)
            rewrite(c, list)
            version++
            return removed
        }
    }

    /** 마이그레이션이 합치는 줄 간격 — 같은 콜의 화면 갱신은 몇 분 안에 끝난다. */
    const val MIGRATE_WINDOW_MS = 5L * 60L * 1000L

    /**
     * 같은 콜 두 줄을 한 줄로 — 요금이 큰 쪽(총액)을 기준으로 삼고, 없는 값만 다른 줄에서 채운다.
     * 처음 잠은 줄의 id·시각은 그대로 둔다(화면이 그 줄을 가리키고, 요약은 배정 시각으로 묶인다).
     */
    private fun mergeRide(a: RideEntry, b: RideEntry): RideEntry {
        val main = if (b.fare > a.fare) b else a
        val other = if (main === a) b else a
        return main.copy(
            id = a.id,
            acceptedAt = minOf(a.acceptedAt, b.acceptedAt),
            origin = richerText(main.origin, other.origin),
            destination = richerText(main.destination, other.destination),
            grade = main.grade.ifBlank { other.grade },
            startedAt = firstPositive(main.startedAt, other.startedAt),
            completedAt = firstPositive(main.completedAt, other.completedAt),
            waitMin = main.waitMin ?: other.waitMin,
            pickupDistM = main.pickupDistM ?: other.pickupDistM,
            rideDistKm = main.rideDistKm ?: other.rideDistKm,
            idleDistKm = main.idleDistKm ?: other.idleDistKm,
            insurance = if (main.insurance != 0) main.insurance else other.insurance,
            tip = if (main.tip != 0) main.tip else other.tip,
            stopover = if (main.stopover != 0) main.stopover else other.stopover,
            transit = if (main.transit != 0) main.transit else other.transit,
            transitKind = main.transitKind.ifBlank { other.transitKind },
            memo = main.memo.ifBlank { other.memo },
            fp = main.fp.ifBlank { other.fp },
            lat = main.lat ?: other.lat,
            lng = main.lng ?: other.lng
        )
    }

    /** 더 자세히 읽힌 주소 — 긴 쪽을 남긴다. */
    private fun richerText(a: String, b: String): String {
        val x = a.trim()
        val y = b.trim()
        return if (y.length > x.length) y else x
    }

    private fun firstPositive(a: Long, b: Long): Long =
        listOf(a, b).filter { it > 0L }.minOrNull() ?: 0L

    private fun rewrite(c: Context, list: List<RideEntry>) {
        try {
            val target = file(c)
            val tmp = File(c.filesDir, "$FILE_NAME.tmp")
            val text = list.sortedByDescending { it.acceptedAt }
                .joinToString("\n") { it.toJson().toString() } + "\n"
            tmp.writeText(text)
            if (target.exists()) target.delete()
            tmp.renameTo(target)
        } catch (_: Exception) {
        }
    }

    /** 테스트·초기화용 — 기기에 쌓인 운행일지를 모두 지운다. */
    fun resetForTest(c: Context) {
        synchronized(lock) {
            cache = null
            try {
                file(c).delete()
            } catch (_: Exception) {
            }
            version++
        }
    }

    /** 테스트용 — 파일은 그대로 두고 캐시만 비운다(디스크에 써 둔 옛 기록을 다시 읽게). */
    fun resetCacheForTest() {
        synchronized(lock) { cache = null }
    }
}
