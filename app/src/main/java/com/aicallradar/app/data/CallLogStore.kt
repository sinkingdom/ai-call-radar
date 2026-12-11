package com.aicallradar.app.data

import android.content.Context
import org.json.JSONObject
import java.io.File

/** 콜 수신 기록을 기기에 JSON Lines 로 쌓는다. 최신이 앞. */
object CallLogStore {
    private const val FILE_NAME = "calls.jsonl"

    /**
     * 기기 보관 한도 — v1.0.29 부터 **30일 · 6,000건**.
     *
     * 구역·시간대 분석에서 '지난주 같은 날'(-7일)까지 보려면 적어도 14일은 남아야 해서
     * 1,200건(짧으면 닷새치)을 30일로 늘렸다. 기기 안에만 쌓이고 서버로 보내지 않는다.
     */
    private const val MAX_KEEP = 6000
    private const val KEEP_DAYS = 30
    private const val KEEP_MS = KEEP_DAYS * 24L * 60L * 60L * 1000L

    private val lock = Any()
    private var cache: MutableList<CallRecord>? = null

    private fun file(c: Context): File = File(c.filesDir, FILE_NAME)

    private fun loadLocked(c: Context) {
        if (cache != null) return
        val list = ArrayList<CallRecord>()
        val f = file(c)
        if (f.exists()) {
            try {
                f.forEachLine { line ->
                    if (line.isNotBlank()) {
                        try {
                            list.add(CallRecord.fromJson(JSONObject(line)))
                        } catch (_: Exception) {
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        list.reverse()
        cache = list
    }

    fun recent(c: Context, limit: Int = 400): List<CallRecord> {
        synchronized(lock) {
            loadLocked(c)
            val list = cache ?: return emptyList()
            return list.take(limit)
        }
    }

    /**
     * 3분 안에 이미 잡힌 같은 콜(같은 앱·같은 요금·같은 동네) — 없으면 null.
     * 화면 전환으로 같은 콜이 다시 잡혔는지 가릴 때 쓴다.
     */
    fun findSameCall(c: Context, identity: CallDedupe.Identity, limit: Int = 40): CallRecord? {
        synchronized(lock) {
            loadLocked(c)
            val list = cache ?: return null
            return CallDedupe.findSameCall(list, identity, limit)
        }
    }

    /** 같은 줄의 값만 고쳐 쓴다(주소가 나중에 더 잘 읽혔을 때). */
    fun update(c: Context, record: CallRecord) {
        synchronized(lock) {
            loadLocked(c)
            val list = cache ?: return
            val i = list.indexOfFirst { it.id == record.id }
            if (i < 0) return
            list[i] = record
            rewrite(c, list)
        }
    }

    fun append(c: Context, record: CallRecord) {
        synchronized(lock) {
            loadLocked(c)
            val list = cache ?: return
            list.add(0, record)
            try {
                file(c).appendText(record.toJson().toString() + "\n")
            } catch (_: Exception) {
            }
            if (list.size > MAX_KEEP) {
                while (list.size > MAX_KEEP) list.removeAt(list.size - 1)
                rewrite(c, list)
            }
            // 보관 기간(30일)이 지난 줄은 파일에서도 지운다 — 분석은 전주 같은 날까지 보기 때문이다.
            val cutoff = maxOf(record.receivedAt, System.currentTimeMillis()) - KEEP_MS
            var dropped = false
            while (list.isNotEmpty() && list.last().receivedAt < cutoff) {
                list.removeAt(list.size - 1)
                dropped = true
            }
            if (dropped) rewrite(c, list)
        }
    }

    /** 테스트용 — 캐시와 파일을 비운다(실제 기기 동작에는 쓰이지 않는다). */
    fun resetForTest(c: Context) {
        synchronized(lock) {
            cache = null
            try {
                file(c).delete()
            } catch (_: Exception) {
            }
        }
    }

    /** 테스트용 — 파일은 그대로 두고 캐시만 비운다. */
    fun resetCacheForTest() {
        synchronized(lock) { cache = null }
    }

    /**
     * 이미 쌓인 수신 콜에서 **같은 콜이 두 줄로 남은 것**을 한 건으로 합친다 (v1.0.20, 한 번만).
     *
     * 화면이 다시 그려지며 요금·주소가 갈려 1분 안에 같은 콜이 두 줄로 들어왔다. 기기 안 파일을
     * 한 번 훑어 1분 안 연달은 같은 콜([CallDedupe.sameCall])을 병합한다. 처음 본 시각·등급을 남기고,
     * 나중 화면에서 더 정확히 읽힌 주소는 채운다.
     *
     * @return 합쳐 없앤 줄 수
     */
    fun migrateDuplicates(c: Context): Int {
        synchronized(lock) {
            loadLocked(c)
            val list = cache ?: return 0
            if (list.size < 2) return 0
            val asc = list.sortedBy { it.receivedAt }
            val out = ArrayList<CallRecord>(asc.size)
            var removed = 0
            for (row in asc) {
                val last = out.lastOrNull()
                if (last != null &&
                    Math.abs(row.receivedAt - last.receivedAt) <= MIGRATE_WINDOW_MS &&
                    Math.abs(row.receivedAt - last.receivedAt) <= CallDedupe.WINDOW_MS &&
                    CallDedupe.sameCall(CallDedupe.identity(last), CallDedupe.identity(row))
                ) {
                    out[out.size - 1] = mergeCall(last, row)
                    removed++
                } else {
                    out.add(row)
                }
            }
            if (removed == 0) return 0
            out.sortByDescending { it.receivedAt }
            list.clear()
            list.addAll(out)
            rewrite(c, list)
            return removed
        }
    }

    /** 마이그레이션이 합치는 줄 간격 — 1분 안에 같은 콜이 두 번 잡힌 것을 화면 갱신으로 본다. */
    const val MIGRATE_WINDOW_MS = 60L * 1000L

    /**
     * 예약콜 목록 화면을 보기만 해 맨들어진 수신 콜을 지운다 (v1.0.28, 판당 한 번).
     *
     * 화면 이름(`예약콜 리스트`)이나 등급 배지(`프리미엄`)가 출발지·도착지로 저장된 줄은 콜이 아니다.
     *
     * @return 지운 줄 수
     */
    fun purgeReservedFakeCalls(c: Context): Int {
        synchronized(lock) {
            loadLocked(c)
            val list = cache ?: return 0
            if (list.isEmpty()) return 0
            val kept = list.filterNot {
                ScreenLabels.isReservedLabel(it.origin) || ScreenLabels.isReservedLabel(it.destination) ||
                    ScreenLabels.isGradeLabel(it.origin) || ScreenLabels.isGradeLabel(it.destination)
            }
            val removed = list.size - kept.size
            if (removed == 0) return 0
            list.clear()
            list.addAll(kept)
            rewrite(c, list)
            return removed
        }
    }

    /**
     * 같은 콜 두 줄을 한 줄로 — 요금이 큰 쪽(총액)을 기준으로, 처음 본 시각·등급은 유지한다.
     *
     * 이 저장소에는 `seen` 만 쌓인다(vanished 는 핑만 보낸다). 그래서 기기 안에서는 화면에서
     * 실제로 본 기록이 기준이고, 더 채워진 주소만 나중 줄에서 가져온다.
     */
    private fun mergeCall(a: CallRecord, b: CallRecord): CallRecord {
        val main = if (b.fare > a.fare) b else a
        val other = if (main === a) b else a
        val enriched = CallDedupe.enrich(main, other)
        return enriched.copy(
            id = a.id,
            receivedAt = minOf(a.receivedAt, b.receivedAt),
            eventAt = a.eventAt,
            badges = if (a.badges.isNotEmpty()) a.badges else b.badges,
            raw = a.raw.ifBlank { b.raw }
        )
    }

    private fun rewrite(c: Context, list: List<CallRecord>) {
        try {
            val target = file(c)
            val tmp = File(c.filesDir, "$FILE_NAME.tmp")
            val text = list.asReversed().joinToString("\n") { it.toJson().toString() } + "\n"
            tmp.writeText(text)
            if (target.exists()) target.delete()
            tmp.renameTo(target)
        } catch (_: Exception) {
        }
    }
}
