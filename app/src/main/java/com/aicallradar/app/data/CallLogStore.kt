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
