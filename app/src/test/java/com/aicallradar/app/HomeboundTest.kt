package com.aicallradar.app

import com.aicallradar.app.data.CallRecord
import com.aicallradar.app.data.Homebound
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

/**
 * 🏠 귀가 콜 찾기 — 기기 기록 집계(v1.0.35).
 *
 * 서버 `/api/analysis/homebound` 와 같은 모양·같은 규칙인지 고정한다.
 * 날짜는 모두 한국 시간(08:00 근무일 기준)이다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeboundTest {

    private val kst = ZoneId.of("Asia/Seoul")

    /** 그 근무일의 `HH:MM`(다음날 새벽 포함) → ms. */
    private fun at(date: String, hhmm: String): Long {
        val (y, mo, d) = date.split("-").map { it.toInt() }
        val (h, mi) = hhmm.split(":").map { it.toInt() }
        val day = if (h < Homebound.SHIFT_START_HOUR) {
            java.time.LocalDate.of(y, mo, d).plusDays(1)
        } else {
            java.time.LocalDate.of(y, mo, d)
        }
        return day.atTime(h, mi).atZone(kst).toInstant().toEpochMilli()
    }

    private fun call(
        date: String,
        time: String,
        origin: String,
        dest: String,
        fare: Int = 0,
        lat: Double? = null,
        lng: Double? = null,
        app: String = "kakao"
    ) = CallRecord(
        id = "$date-$time-$origin-$dest",
        receivedAt = at(date, time),
        eventAt = at(date, time),
        pkg = "pkg",
        app = app,
        type = "normal",
        origin = origin,
        destination = dest,
        fare = fare,
        isCash = false,
        netFare = fare,
        badges = emptyList(),
        fp = "fp-$origin-$dest-$time",
        zoneId = "hanti",
        raw = "",
        lat = lat,
        lng = lng
    )

    // ------------------------------------------------------------- 근무일 경계

    @Test
    fun `근무일은 08시에 바뀐다`() {
        val d = "2026-12-12"
        assertEquals(d, Homebound.shiftDate(at(d, "08:00")))
        assertEquals(d, Homebound.shiftDate(at(d, "23:59")))
        assertEquals(d, Homebound.shiftDate(at(d, "03:10")))     // 다음날 새벽도 같은 근무일
        assertEquals(d, Homebound.shiftDate(at(d, "07:59")))     // 다음날 아침 07:59 도 같은 근무일
        assertEquals(0, Homebound.shiftMinute(at(d, "08:00")))
        assertEquals(1439, Homebound.shiftMinute(at(d, "07:59")))
        assertEquals(959, Homebound.shiftMinute(at(d, "23:59")))
        assertEquals("07:59", Homebound.hhmm(1439))   // 근무일 마지막 분 = 다음날 아침 07:59
        assertEquals("23:59", Homebound.hhmm(959))
        assertEquals("08:00", Homebound.hhmm(0))
    }

    // ------------------------------------------------------------- 도착지 검색

    @Test
    fun `도착지 글자가 들어 있으면 찾고 공백은 무시한다`() {
        val rows = listOf(
            call("2026-12-12", "21:00", "강남구 대치동", "화성시 동탄구 산척동", 42000, 37.494, 127.063),
            call("2026-12-12", "21:30", "강남구 역삼동", "성남시분당구 정자동", 32000, 37.5, 127.03),
            call("2026-12-12", "22:00", "강남구 대치동", "", 15000)
        )
        val d = Homebound.analyze(rows, "동탄", "2026-12-12", "2026-12-12")
        assertTrue(d.getBoolean("ok"))
        assertEquals(1, d.getInt("count"))
        assertEquals(3, d.getInt("scanned"))
        assertEquals(2, d.getInt("with_dest"))   // 도착지를 못 읽은 콜은 빼고 센다
        assertEquals("동탄", d.getString("dest"))

        val bun = Homebound.analyze(rows, "분당", "2026-12-12", "2026-12-12")
        assertEquals(1, bun.getInt("count"))      // `성남시분당구` 붙여 쓴 표기도 찾는다
        assertEquals(0, Homebound.analyze(rows, "", "2026-12-12", "2026-12-12").getInt("count"))
    }

    @Test
    fun `같은 콜이 여러 줄이면 한 건으로 센다`() {
        val rows = listOf(
            call("2026-12-12", "21:10", "강남구 대치동", "분당구 정자동", 32000, 37.494, 127.063),
            call("2026-12-12", "21:10", "강남구 대치동", "분당구 정자동", 32000, 37.495, 127.062)
        )
        val d = Homebound.analyze(rows, "분당", "2026-12-12", "2026-12-12")
        assertEquals(1, d.getInt("count"))
        assertEquals(1, d.getInt("scanned"))
    }

    @Test
    fun `기간 밖 기록은 세지 않는다`() {
        val rows = listOf(
            call("2026-12-11", "21:00", "강남구 대치동", "분당구 정자동", 30000),
            call("2026-12-12", "21:00", "강남구 대치동", "분당구 수내동", 31000)
        )
        assertEquals(2, Homebound.analyze(rows, "분당", "2026-12-11", "2026-12-12").getInt("count"))
        assertEquals(1, Homebound.analyze(rows, "분당", "2026-12-12", "2026-12-12").getInt("count"))
        // 최근 7일(12/06~12/12)에도 둘 다 들어온다
        assertEquals(2, Homebound.analyze(rows, "분당", "2026-12-06", "2026-12-12").getInt("count"))
    }

    // ------------------------------------------------------------- 출발 동네·시간대

    @Test
    fun `출발 동네는 많이 뜬 순서로 묶고 구가 붙은 이름으로 보여 준다`() {
        val rows = listOf(
            call("2026-12-12", "21:00", "청담동", "분당구 정자동", 30000, 37.52, 127.04),
            call("2026-12-12", "21:20", "강남구 청담동", "분당구 수내동", 33000, 37.522, 127.042),
            call("2026-12-12", "22:00", "강남구 대치동", "분당구 서현동", 21000, 37.494, 127.063),
            call("2026-12-12", "22:10", "", "분당구 이매동", 25000)
        )
        val d = Homebound.analyze(rows, "분당", "2026-12-12", "2026-12-12")
        assertEquals(4, d.getInt("count"))
        assertEquals(1, d.getInt("origin_unknown"))
        val origins = d.getJSONArray("origins")
        assertEquals(2, origins.length())
        assertEquals("강남구 청담동", origins.getJSONObject(0).getString("name"))
        assertEquals(2, origins.getJSONObject(0).getInt("count"))
        assertEquals(31500, origins.getJSONObject(0).getInt("avg_fare"))
        assertEquals(33000, origins.getJSONObject(0).getInt("max_fare"))
        assertEquals(0.5, origins.getJSONObject(0).getDouble("share"), 0.001)
        assertFalse(origins.getJSONObject(0).isNull("lat"))
        assertEquals("강남구 대치동", origins.getJSONObject(1).getString("name"))
    }

    @Test
    fun `30분과 1시간 칸을 만들고 피크를 찾는다`() {
        val rows = listOf(
            call("2026-12-12", "21:05", "대치동", "분당구 정자동"),
            call("2026-12-12", "21:25", "대치동", "분당구 수내동"),
            call("2026-12-12", "21:55", "역삼동", "분당구 서현동"),
            call("2026-12-12", "23:10", "대치동", "분당구 이매동")
        )
        val d = Homebound.analyze(rows, "분당", "2026-12-12", "2026-12-12")
        val b30 = d.getJSONArray("buckets30")
        assertEquals(3, b30.length())
        assertEquals("21:00", b30.getJSONObject(0).getString("start"))
        assertEquals("21:29", b30.getJSONObject(0).getString("end"))
        assertEquals(2, b30.getJSONObject(0).getInt("count"))
        assertEquals("23:00", b30.getJSONObject(2).getString("start"))
        val b60 = d.getJSONArray("buckets60")
        assertEquals(2, b60.length())
        assertEquals(3, b60.getJSONObject(0).getInt("count"))
        assertEquals("21:00", d.getJSONObject("peak30").getString("start"))
        assertEquals(2, d.getJSONObject("peak30").getInt("count"))
    }

    // ------------------------------------------------------------- 지도 핀

    @Test
    fun `핀은 좌표가 있는 콜만 최신순으로 담는다`() {
        val rows = listOf(
            call("2026-12-11", "21:00", "대치동", "분당구 정자동", 30000, 37.494, 127.063),
            call("2026-12-12", "21:00", "역삼동", "분당구 수내동", 31000, 37.5, 127.03),
            call("2026-12-12", "23:30", "삼성동", "분당구 서현동", 33000, 37.51, 127.06),
            call("2026-12-12", "22:00", "청담동", "분당구 이매동", 29000)   // 좌표 없음
        )
        val d = Homebound.analyze(rows, "분당", "2026-12-11", "2026-12-12")
        val pts = d.getJSONArray("points")
        assertEquals(3, pts.length())
        assertEquals("23:30", pts.getJSONObject(0).getString("t"))
        assertEquals("2026-12-12", pts.getJSONObject(0).getString("d"))
        assertEquals("2026-12-11", pts.getJSONObject(2).getString("d"))
        assertEquals("대치동", pts.getJSONObject(2).getString("o"))
        assertEquals(30000, pts.getJSONObject(2).getInt("f"))
        assertEquals(37.51, pts.getJSONObject(0).getDouble("la"), 0.0001)
        assertEquals(4, d.getInt("points_total"))
    }

    @Test
    fun `많이 간 곳은 시 군 구 이름으로 센다`() {
        val rows = listOf(
            call("2026-12-12", "21:00", "대치동", "화성시동탄구 산척동"),
            call("2026-12-12", "21:10", "역삼동", "화성시 동탄구 여울동"),
            call("2026-12-12", "21:20", "청담동", "동탄구 청계동")
        )
        val d = Homebound.analyze(rows, "동탄", "2026-12-12", "2026-12-12")
        val top = d.getJSONArray("top_dests")
        val names = (0 until top.length()).map { top.getJSONObject(it).getString("name") }
        assertTrue(names.contains("동탄구"))
        assertTrue(names.contains("화성시"))
    }

    // ------------------------------------------------------------- 기록 JSON

    @Test
    fun `콜 기록에 좌표가 저장되고 다시 읽힌다`() {
        val c = call("2026-12-12", "21:00", "대치동", "분당구 정자동", 30000, 37.4941, 127.0632)
        val back = CallRecord.fromJson(c.toJson())
        assertEquals(37.4941, back.lat!!, 0.00001)
        assertEquals(127.0632, back.lng!!, 0.00001)
        // 옛 기록(좌표 없음)은 null 로 읽힌다
        val old = JSONObject(c.toJson().toString()).apply { remove("la"); remove("ln") }
        assertNull(CallRecord.fromJson(old).lat)
        assertNull(CallRecord.fromJson(old).lng)
    }

    @Test
    fun `동네 열쇠와 날짜 라벨`() {
        assertEquals(Homebound.originKey("청담동"), Homebound.originKey("강남구 청담동"))
        assertTrue(Homebound.originKey("성남시 중원구 중앙동") != Homebound.originKey("수원시 팔달구 중앙동"))
        assertEquals("12/12", Homebound.label("2026-12-12", "2026-12-12"))
        assertEquals("12/06 ~ 12/12", Homebound.label("2026-12-06", "2026-12-12"))
    }
}
