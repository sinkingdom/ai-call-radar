package com.aicallradar.app.data

import android.content.Context
import org.json.JSONObject
import java.io.File

/** 콜 수신 기록을 기기에 JSON Lines 로 쌓는다. 최신이 앞. */
object CallLogStore {
    private const val FILE_NAME = "calls.jsonl"
    private const val MAX_KEEP = 1200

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
