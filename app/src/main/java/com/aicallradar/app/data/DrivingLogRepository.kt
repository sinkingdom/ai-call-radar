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

    /** 이미 같은 콜(fp)이 창 안에 있으면 false. 새로 넣었으면 true. */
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
}
