package com.aicallradar.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 🏠 귀가 콜 찾기 — **기기 기록으로만** 도착지 하나를 거꾸로 본다(v1.0.35).
 *
 * 서버 `/api/analysis/homebound` 와 같은 모양(JSON)을 만든다. 서버에 못 닿을 때
 * 앱 안 웹뷰가 `AICallRadarNative.homebound(...)` 로 불러 이 결과를 그대로 그린다.
 *
 * - 기간은 근무일(08:00~다음날 07:59) 기준 `from`~`to` (YYYY-MM-DD, 양끝 포함).
 * - 도착지 검색은 공백을 지우고 글자가 들어 있는지로 본다(`화성시 동탄구` ⊃ `동탄`).
 * - 출발 동네는 구·동 이름 그대로 세되, 시·군이 앞에 있으면 함께 묶어 다른 도시의 같은 동과 섞지 않는다.
 * - 좌표가 없는 옛 기록은 지도 핀에서만 빠지고 집계에는 들어간다.
 */
object Homebound {

    const val SHIFT_START_HOUR = 8
    const val CHIPS = "오산,동탄,수원,인천,분당,일산,강남,평택"
    private const val MAX_POINTS = 600

    private val KST: ZoneId = ZoneId.of("Asia/Seoul")
    private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    /** 근무일(08:00 기준) 문자열. */
    fun shiftDate(ts: Long): String {
        val t = Instant.ofEpochMilli(ts).atZone(KST)
        val d = if (t.hour < SHIFT_START_HOUR) t.minusDays(1) else t
        return d.format(DATE_FMT)
    }

    /** 근무일 08:00 부터 지난 분(0~1439). */
    fun shiftMinute(ts: Long): Int {
        val t = Instant.ofEpochMilli(ts).atZone(KST)
        val m = t.hour * 60 + t.minute - SHIFT_START_HOUR * 60
        return if (m < 0) m + 24 * 60 else m
    }

    fun hhmm(minuteOfShift: Int): String {
        val m = (SHIFT_START_HOUR * 60 + minuteOfShift) % (24 * 60)
        return String.format(Locale.KOREA, "%02d:%02d", m / 60, m % 60)
    }

    fun flat(text: String?): String = (text ?: "").replace(Regex("\\s+"), "")

    /** 도착지 글자에서 시·군·구 이름 — `화성시동탄구 산척동` → [화성시, 동탄구]. */
    fun regionTokens(text: String?): List<String> {
        val out = ArrayList<String>()
        val m = Regex("[가-힣]{2,6}?(?:시|군|구)").findAll(text ?: "")
        for (g in m) {
            val t = g.value
            if (t !in out) out.add(t)
        }
        return out
    }

    /** 같은 동네 묶음 열쇠 — `강남구 청담동`과 `청담동`은 한 곳, 시가 다르면 따로. */
    fun originKey(name: String): String {
        val toks = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (toks.isEmpty()) return ""
        val city = toks.dropLast(1).firstOrNull { it.endsWith("시") || it.endsWith("군") } ?: ""
        return city + "|" + toks.last()
    }

    private fun displayName(names: Map<String, Int>): String {
        var best = ""
        var bestScore = -1
        for ((name, n) in names) {
            val toks = name.split(" ")
            val full = if (toks.dropLast(1).any { it.endsWith("시") || it.endsWith("군") || it.endsWith("구") }) 1 else 0
            val score = full * 10000 + n * 100 + name.length
            if (score > bestScore) {
                bestScore = score
                best = name
            }
        }
        return best
    }

    private fun buckets(rows: List<Pair<Int, Int>>, size: Int): JSONArray {
        val acc = sortedMapOf<Int, Int>()
        for ((minute, _) in rows) {
            val idx = minute.coerceIn(0, 1439) / size
            acc[idx] = (acc[idx] ?: 0) + 1
        }
        val arr = JSONArray()
        for ((idx, count) in acc) {
            val start = idx * size
            val end = minOf(start + size - 1, 1439)
            arr.put(JSONObject().apply {
                put("start", hhmm(start))
                put("end", hhmm(end))
                put("count", count)
            })
        }
        return arr
    }

    private fun peakOf(buckets: JSONArray): JSONObject? {
        if (buckets.length() == 0) return null
        var best = buckets.getJSONObject(0)
        for (i in 1 until buckets.length()) {
            val b = buckets.getJSONObject(i)
            if (b.optInt("count") > best.optInt("count")) best = b
        }
        return best
    }

    /**
     * 기기 기록으로 집계한다.
     *
     * @return `/api/analysis/homebound` 와 같은 키를 가진 JSON (`local=true` 표시는 웹이 붙인다)
     */
    fun analyze(
        records: List<CallRecord>,
        dest: String,
        from: String,
        to: String
    ): JSONObject {
        val q = flat(dest)
        // 같은 콜이 여러 기기·화면에서 잡혀 두 줄로 남아도 **한 건**으로 센다(서버와 같은 규칙).
        val seenCalls = LinkedHashSet<String>()
        val inRange = records.filter { r ->
            val d = shiftDate(r.receivedAt)
            if (d < from || d > to) return@filter false
            val key = d + "|" + shiftMinute(r.receivedAt) + "|" + r.origin + "|" + r.destination + "|" + r.fare
            seenCalls.add(key)
        }
        val matched = inRange.filter { q.isNotEmpty() && flat(it.destination).contains(q) }
        val withDest = inRange.count { flat(it.destination).isNotEmpty() }

        val origins = LinkedHashMap<String, MutableList<CallRecord>>()
        val names = LinkedHashMap<String, MutableMap<String, Int>>()
        var originUnknown = 0
        for (r in matched) {
            val name = r.origin.trim()
            if (name.isEmpty()) {
                originUnknown++
                continue
            }
            val key = originKey(name)
            origins.getOrPut(key) { ArrayList() }.add(r)
            val nm = names.getOrPut(key) { LinkedHashMap() }
            nm[name] = (nm[name] ?: 0) + 1
        }

        val originArr = JSONArray()
        val originRows = origins.map { (key, rows) -> key to rows }
            .sortedWith(compareByDescending<Pair<String, List<CallRecord>>> { it.second.size }
                .thenBy { displayName(names[it.first] ?: emptyMap()) })
        for ((key, rows) in originRows.take(30)) {
            val fares = rows.mapNotNull { it.fare.takeIf { f -> f > 0 } }
            var latSum = 0.0
            var lngSum = 0.0
            var geo = 0
            for (r in rows) {
                val la = r.lat
                val ln = r.lng
                if (la != null && ln != null) {
                    latSum += la
                    lngSum += ln
                    geo++
                }
            }
            val b30 = buckets(rows.map { shiftMinute(it.receivedAt) to 0 }, 30)
            val peak = peakOf(b30)
            originArr.put(JSONObject().apply {
                put("name", displayName(names[key] ?: emptyMap()))
                put("count", rows.size)
                put("share", if (matched.isEmpty()) 0.0 else rows.size.toDouble() / matched.size)
                if (geo > 0) {
                    put("lat", Math.round(latSum / geo * 100000.0) / 100000.0)
                    put("lng", Math.round(lngSum / geo * 100000.0) / 100000.0)
                }
                if (fares.isNotEmpty()) {
                    put("avg_fare", Math.round(fares.average()).toInt())
                    put("max_fare", fares.max())
                }
                if (peak != null) {
                    put("peak", JSONObject().apply {
                        put("start", peak.optString("start"))
                        put("end", peak.optString("end"))
                        put("count", peak.optInt("count"))
                    })
                }
            })
        }

        val minuteRows = matched.map { shiftMinute(it.receivedAt) to 0 }
        val b30 = buckets(minuteRows, 30)
        val b60 = buckets(minuteRows, 60)

        val points = matched.filter { it.lat != null && it.lng != null }
            .sortedWith(compareByDescending<CallRecord> { shiftDate(it.receivedAt) }
                .thenByDescending { shiftMinute(it.receivedAt) })
            .take(MAX_POINTS)
            .map { r ->
                JSONObject().apply {
                    put("la", r.lat)
                    put("ln", r.lng)
                    put("o", r.origin)
                    put("dz", r.destination)
                    if (r.fare > 0) put("f", r.fare)
                    put("t", hhmm(shiftMinute(r.receivedAt)))
                    put("d", shiftDate(r.receivedAt))
                }
            }

        val destNames = LinkedHashMap<String, Int>()
        for (r in matched) {
            for (t in regionTokens(r.destination)) destNames[t] = (destNames[t] ?: 0) + 1
        }
        val topDests = JSONArray()
        destNames.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }
            .thenBy { it.key }).take(8).forEach { (name, n) ->
            topDests.put(JSONObject().put("name", name).put("count", n))
        }

        val fares = matched.mapNotNull { it.fare.takeIf { f -> f > 0 } }
        val destFrom = inRange.filter { flat(it.destination).isNotEmpty() }
            .minOfOrNull { shiftDate(it.receivedAt) } ?: ""

        return JSONObject().apply {
            put("ok", true)
            put("local", true)
            put("dest", dest.trim())
            put("query", q)
            put("date", if (from == to) from else JSONObject.NULL)
            put("days", if (from == to) 1 else 0)
            put("from", from)
            put("to", to)
            put("label", label(from, to))
            put("note", "")
            put("chips", JSONArray(CHIPS.split(",")))
            put("count", matched.size)
            put("scanned", inRange.size)
            put("with_dest", withDest)
            put("share", if (inRange.isEmpty()) 0.0 else matched.size.toDouble() / inRange.size)
            put("origin_unknown", originUnknown)
            put("origins", originArr)
            put("buckets30", b30)
            put("buckets60", b60)
            put("peak30", peakOf(b30) ?: JSONObject.NULL)
            put("peak60", peakOf(b60) ?: JSONObject.NULL)
            put("points", JSONArray(points))
            put("points_total", matched.size)
            put("top_dests", topDests)
            put("dest_from", destFrom)
            if (fares.isNotEmpty()) {
                put("avg_fare", Math.round(fares.average()).toInt())
                put("max_fare", fares.max())
            }
        }
    }

    /** `12/06 ~ 12/12` / 같은 날이면 `12/12`. */
    fun label(from: String, to: String): String {
        fun md(d: String) = if (d.length == 10) d.substring(5).replace('-', '/') else d
        return if (from == to) md(from) else md(from) + " ~ " + md(to)
    }
}
