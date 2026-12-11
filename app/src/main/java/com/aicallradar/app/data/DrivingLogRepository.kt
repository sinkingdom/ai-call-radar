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
     * 이미 쌓인 운행일지에서 **같은 콜이 두 줄로 남은 것**을 한 건으로 합치고, **가짜 줄**을 걷어 낸다
     * (v1.0.20 → v1.0.22, 판당 한 번).
     *
     * 배정·도착알림 화면이 다시 그려질 때마다 지문이 달라져 두 번째 줄이 생겼다. 앱을 업데이트해도
     * 지난 기록은 그대로 남으므로, 기기 안 파일을 한 번 훑어 연달은 같은 콜을 병합한다.
     *
     * - 창은 30분([RideMerge.WINDOW_MS]) — 배정 뒤 5~30분 지나 `도착알림`·`운행종료` 화면에서
     *   두 번째 줄이 생긴 경우까지 잡는다. 다만 **서로 다른 정상 운행 2건**은 합치지 않는다.
     * - `도착지 → 도착지 ?` 처럼 출발지·도착지가 라벨 글자로 찍힌 줄과, 도착지 없이 운행 기록도 없는
     *   미완성 줄은 합치고 남은 뒤에도 지운다([RideMerge.isFakeRow]).
     * - 손으로 넣은 줄(`auto=false`)과 제외 표시한 줄은 건드리지 않고, 운행 시작·완료 시각과 더 자세히
     *   읽힌 주소는 남긴다.
     *
     * @return 합치거나 지워 없앤 줄 수
     */
    fun migrateDuplicates(c: Context): Int {
        synchronized(lock) {
            val list = ensure(c)
            if (list.isEmpty()) return 0
            val asc = list.sortedBy { it.acceptedAt }
            val merged = ArrayList<RideEntry>(asc.size)
            var removed = 0
            for (row in asc) {
                val last = merged.lastOrNull()
                if (last != null && RideMerge.shouldMerge(last, row)) {
                    merged[merged.size - 1] = mergeRide(last, row)
                    removed++
                } else {
                    merged.add(row)
                }
            }
            // 합치고도 남은 가짜 줄(`도착지 → 도착지 ?`)은 매출 합계를 부풀리므로 걷어 낸다.
            val kept = merged.filterNot { RideMerge.isFakeRow(it) }.sortedByDescending { it.acceptedAt }
            removed += merged.size - kept.size
            if (removed == 0) return 0
            list.clear()
            list.addAll(kept)
            rewrite(c, list)
            version++
            return removed
        }
    }

    /** v1.0.20 마이그레이션이 쓰던 창 — 옛 호출·테스트 호환용. 이제 [RideMerge.WINDOW_MS] 를 쓴다. */
    const val MIGRATE_WINDOW_MS = RideMerge.WINDOW_MS

    /**
     * 예약콜 목록을 열어 본 것만으로 쌓인 가짜 운행을 지운다 (v1.0.28, 판당 한 번).
     *
     * `프리미엄 → 예약콜 리스트` 처럼 화면 이름·등급 배지가 주소 칸에 들어간 줄은 운행이 아니다.
     * 사용자 스크린샷(2026-12-12 `IMG_8948`)의 `52건 · 1,616,208원`을 지난 기록에서도 바로잡는다.
     *
     * @return 지운 줄 수
     */
    fun purgeReservedFakeRows(c: Context): Int {
        synchronized(lock) {
            val list = ensure(c)
            if (list.isEmpty()) return 0
            val kept = list.filterNot { RideMerge.isReservedFakeRow(it) }
            val removed = list.size - kept.size
            if (removed == 0) return 0
            list.clear()
            list.addAll(kept)
            rewrite(c, list)
            version++
            return removed
        }
    }

    /**
     * 제휴(070) 콜 제안·전화연결 화면이 남긴 가짜 운행을 지운다 (v1.0.30, 판당 한 번).
     *
     * 사용자 스크린샷(2026-12-12 `IMG_8953`)의 `제휴(070)` 0분 운행 7건처럼, 잡지도 않은 콜이
     * 운행일지에 쌓여 하루 24건이 됐다(실제 14건). 자동 기록 중 **운행 시작·완료가 없고**
     * 8,000원 미만이거나 제휴(070) 등급인 줄만 지운다([RideMerge.isOfferFakeRow]).
     *
     * @return 지운 줄 수
     */
    fun purgeOfferFakeRows(c: Context): Int {
        synchronized(lock) {
            val list = ensure(c)
            if (list.isEmpty()) return 0
            val kept = list.filterNot { RideMerge.isOfferFakeRow(it) }
            val removed = list.size - kept.size
            if (removed == 0) return 0
            list.clear()
            list.addAll(kept)
            rewrite(c, list)
            version++
            return removed
        }
    }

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
            // `도착지`·`바로 길안내` 같은 라벨 문구 대신 정상 주소를 남긴다(v1.0.22).
            origin = RideMerge.richerAddress(main.origin, other.origin),
            destination = RideMerge.richerAddress(main.destination, other.destination),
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
