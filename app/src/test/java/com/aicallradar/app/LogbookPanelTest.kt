package com.aicallradar.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.aicallradar.app.data.DrivingLogRepository
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.RideEntry
import com.aicallradar.app.data.RunStyle
import com.aicallradar.app.data.ShiftClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.annotation.Config

/**
 * 안드로이드 네이티브 운행일지(v1.0.17) — 웹(v1.0.13~)과 같은 모양이 실제 화면에 그려지는지 본다.
 * 6칸 격자 표(머리글), 콜마다 2칸 AI 분석 행, 맨 아래 종합 분석표, 스타일 칩, 달력·설정 유지.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LogbookPanelTest {

    private fun ctx(): Context = RuntimeEnvironment.getApplication()

    @Before
    fun reset() {
        ctx().getSharedPreferences("aicall_trial", Context.MODE_PRIVATE).edit().clear().commit()
        ctx().getSharedPreferences("aicall_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        DrivingLogRepository.resetForTest(ctx())
    }

    private fun launch(): Activity {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.findViewById<TextView>(R.id.tabLog).performClick()
        shadowOf(activity.mainLooper).idle()
        return activity
    }

    /** 오늘(근무일 안) 콜 두 건 — 1번 완료 19:25 → 2번 배정 19:47(대기 22분). */
    private fun seedTwoRides() {
        // 근무일(08:00) 안의 고정 시각으로 잡는다 — 아침 8~9시에 테스트를 돌려도
        // 1번 콜(09:00)이 전날 근무일로 넘어가지 않는다(시간 의존 실패 방지).
        val base = ShiftClock.shiftStartMs(ShiftClock.shiftDate(System.currentTimeMillis()))
        val first = RideEntry(
            id = "ui-1",
            acceptedAt = base + 60 * 60_000L,          // 09:00
            app = "kakao",
            origin = "역삼동",
            destination = "삼성동",
            fare = 18000,
            pickupDistM = 400,
            rideDistKm = 4.2,
            startedAt = base + 65 * 60_000L,           // 09:05
            completedAt = base + 80 * 60_000L,         // 09:20
            grade = "normal"
        )
        val second = RideEntry(
            id = "ui-2",
            acceptedAt = base + 102 * 60_000L,         // 09:42 — 앞 콜 완료에서 22분
            app = "kakao",
            origin = "청담동",
            destination = "청담동",
            fare = 9000,
            pickupDistM = 200,
            rideDistKm = 1.8,
            startedAt = base + 105 * 60_000L,          // 09:45
            completedAt = base + 120 * 60_000L,        // 10:00
            grade = "vip"
        )
        DrivingLogRepository.appendIfNew(ctx(), first)
        DrivingLogRepository.appendIfNew(ctx(), second)
    }

    private fun texts(root: View): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v is TextView && v.visibility == View.VISIBLE) out.add((v.text ?: "").toString())
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }

    @Test
    fun tableShowsSixColumnHeaderAndOneRowPerCall() {
        seedTwoRides()
        val activity = launch()

        val table = texts(activity.findViewById(R.id.logTableHost))
        for (title in listOf("#", "출발 → 도착", "이동", "운행", "대기", "금액")) {
            assertTrue("머리글 '$title'", table.contains(title))
        }
        assertTrue("1번 콜 경로", table.contains("역삼동 → 삼성동"))
        assertTrue("2번 콜 경로", table.contains("청담동 → 청담동"))
        // 금액 칸은 그 콜을 받은 앱의 단위(카카오T P)를 쓴다
        assertTrue("카카오T 금액은 P 단위: $table", table.contains("18,000P"))
        // 대기 칸: 앞 콜 완료 → 이 콜 배정 22분
        assertTrue("대기 22분: $table", table.contains("22분"))
    }

    @Test
    fun everyCallHasItsOwnTwoCellAiAnalysisRow() {
        seedTwoRides()
        val activity = launch()
        val table = texts(activity.findViewById(R.id.logTableHost))

        assertEquals("콜마다 AI 분석 이름표", 2, table.count { it == "🤖 AI 분석" })
        // 조언은 숫자 나열이 아니라 문장으로 끝난다
        val advices = table.filter { it.length > 15 && it.trim().endsWith(".") && it.contains("콜") }
        assertTrue("조언 문장: $table", advices.isNotEmpty())
        // 앞 콜 완료 → 이 콜까지 22분 공백은 '⏱ 대기김' 배지
        assertTrue("배지: $table", table.contains("⏱ 대기김"))
    }

    @Test
    fun totalsAndSummaryTableSitUnderTheGrid() {
        seedTwoRides()
        val activity = launch()

        val table = texts(activity.findViewById(R.id.logTableHost))
        assertTrue("합계 줄: $table", table.any { it.startsWith("합계 2건") })

        val summary = texts(activity.findViewById(R.id.logSummaryHost))
        assertTrue("종합 분석표 머리: $summary", summary.any { it.contains("📊 종합 분석표") })
        for (key in listOf("① 핵심 지표", "② 잘된 구간", "공백 원인", "③ 오늘 총평", "다음 전략")) {
            assertTrue("종합 분석표 '$key'", summary.contains(key))
        }
    }

    @Test
    fun styleChipsSwitchWhatTheAnalysisCounts() {
        seedTwoRides()
        val activity = launch()

        val chips = texts(activity.findViewById(R.id.logStyleHost))
        for (name in listOf("삥", "단거리", "중거리", "장거리", "믹스")) {
            assertTrue("스타일 칩 '$name': $chips", chips.contains(name))
        }
        assertTrue(texts(activity.findViewById(R.id.logStyleCut)).first().startsWith("믹스 기준"))

        // ⚡ 삥 칩을 누르면 삥 기준으로 다시 계산하고, 고른 스타일은 기기에 남긴다
        val bang = findRowWith(activity.findViewById(R.id.logStyleHost), "삥")
        assertNotNull(bang)
        bang!!.performClick()
        shadowOf(activity.mainLooper).idle()

        assertTrue(texts(activity.findViewById(R.id.logStyleCut)).first().startsWith("삥 기준"))
        assertEquals(RunStyle.BBANG, Prefs.runStyle(ctx()))
        val table = texts(activity.findViewById(R.id.logTableHost))
        assertTrue("삥 기준 표: $table", table.any { it.contains("삥") })
    }

    /**
     * 고른 스타일 칩만 파란 강조(bg_style_on·파란 글자)로 남아야 한다.
     * 예전에는 칩을 한 번만 만들어 두고 강조를 다시 칠하지 않아, 눌러도 처음 고른 칩에 파란 테두리가
     * 그대로 붙어 있었다(사용자 제보 2026-12-11 "파란색 쳐져 있는 게 안 넘어가고 고정돼 있다").
     */
    @Test
    fun styleChipHighlightMovesWithEveryTap() {
        seedTwoRides()
        val activity = launch()
        val host = activity.findViewById<LinearLayout>(R.id.logStyleHost)

        // 처음에는 기본값 믹스 한 칩만 켜져 있다
        assertEquals("처음 강조", listOf("믹스"), selectedStyleNames(host))

        val accent = activity.getColor(R.color.accent)
        val muted = activity.getColor(R.color.muted)

        for (name in listOf("삥", "단거리", "중거리", "장거리", "믹스")) {
            findRowWith(host, name)!!.performClick()
            shadowOf(activity.mainLooper).idle()

            assertEquals("$name 누른 뒤 강조", listOf(name), selectedStyleNames(host))
            // 켜진 칩은 파란 글자, 꺼진 칩은 회색 글자 — 배경(bg_style_on/off)과 같은 상태를 따라간다
            for (other in listOf("삥", "단거리", "중거리", "장거리", "믹스")) {
                val label = chipNameView(host, other)
                assertEquals(
                    "$name 누른 뒤 '$other' 글자색",
                    if (other == name) accent else muted,
                    label.currentTextColor
                )
                assertEquals(
                    "$name 누른 뒤 '$other' 선택 상태",
                    other == name,
                    findRowWith(host, other)!!.isSelected
                )
            }
            // 분석 기준 안내문도 같이 따라온다
            val cut = texts(activity.findViewById(R.id.logStyleCut)).first()
            assertTrue("$name 분석 기준문: $cut", cut.startsWith("$name 기준"))
            assertEquals(
                "$name 기기에 저장된 스타일",
                RunStyle.values().first { it.shortName == name },
                Prefs.runStyle(ctx())
            )
        }

        // 이미 고른 칩을 다시 눌러도 강조는 그 칩에 남는다(예전엔 아무 일도 안 일어났다)
        findRowWith(host, "믹스")!!.performClick()
        shadowOf(activity.mainLooper).idle()
        assertEquals("같은 칩 다시 누르기", listOf("믹스"), selectedStyleNames(host))
    }

    /** 강조된(파란) 칩의 이름 — isSelected 가 켜진 칩에 적힌 스타일 이름. */
    private fun selectedStyleNames(host: LinearLayout): List<String> {
        val names = listOf("삥", "단거리", "중거리", "장거리", "믹스")
        val out = mutableListOf<String>()
        for (i in 0 until host.childCount) {
            val chip = host.getChildAt(i)
            if (!chip.isSelected) continue
            texts(chip).firstOrNull { names.contains(it) }?.let { out.add(it) }
        }
        return out
    }

    /** 칩 안의 스타일 이름 TextView(굵은 글씨 줄). */
    private fun chipNameView(host: LinearLayout, name: String): TextView {
        val chip = findRowWith(host, name)!!
        return findText(chip, name)!!
    }

    @Test
    fun tappingACallRowOpensTheEditDialog() {
        seedTwoRides()
        val activity = launch()

        val row = findRowWith(activity.findViewById(R.id.logTableHost), "역삼동 → 삼성동")
        assertNotNull("콜 행", row)
        row!!.performClick()
        shadowOf(activity.mainLooper).idle()

        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull(dialog)
        assertEquals("역삼동 → 삼성동", shadowOf(dialog as AlertDialog).title.toString())
    }

    @Test
    fun keptPartsStillWork() {
        seedTwoRides()
        val activity = launch()

        // 달력 · 앱별 비교 · 복귀 교통편 · 보험료 · 자동기록 스위치
        assertNotNull(activity.findViewById<View>(R.id.logCalendar))
        assertNotNull(activity.findViewById<View>(R.id.logAppCompare))
        assertNotNull(activity.findViewById<View>(R.id.etLogInsurance))
        assertNotNull(activity.findViewById<View>(R.id.swLogAuto))
        assertNotNull(activity.findViewById<View>(R.id.btnAddRide))
        assertNotNull(activity.findViewById<View>(R.id.returnCardHost))
    }

    @Test
    fun emptyDayHidesTheGridAndShowsTheHint() {
        val activity = launch()
        assertEquals(View.GONE, activity.findViewById<View>(R.id.logTableFrame).visibility)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.tvLogEmpty).visibility)
    }


    /** 격자 정렬 — 머리글과 콜 행의 칸 경계가 같은 x 에서 만나야 세로선이 한 줄로 선다. */
    @Test
    fun headerAndRowsShareTheSameColumnEdges() {
        seedTwoRides()
        val activity = launch()
        val table = activity.findViewById<LinearLayout>(R.id.logTableHost)
        val header = table.getChildAt(0) as LinearLayout
        val firstCall = table.getChildAt(1) as LinearLayout
        val aiRow = table.getChildAt(2) as LinearLayout

        assertEquals("머리글 6칸", 6, header.childCount)
        assertEquals("콜 행 6칸", 6, firstCall.childCount)
        for (i in 0 until 6) {
            val h = header.getChildAt(i)
            val c = firstCall.getChildAt(i)
            assertEquals("$i 번 칸 왼쪽 경계", h.left, c.left)
            assertEquals("$i 번 칸 폭", h.width, c.width)
            assertTrue("$i 번 칸 오른쪽 경계", h.right == c.right)
        }
        // 칸마다 격자선(테두리)이 그려진다 — 마지막 칸만 오른쪽 선이 없다
        for (i in 0 until 5) assertNotNull("$i 번 칸 세로선", firstCall.getChildAt(i).background)

        assertEquals("AI 분석 행은 2칸", 2, aiRow.childCount)
        val leftW = aiRow.getChildAt(0).width
        val rightW = aiRow.getChildAt(1).width
        assertTrue("왼쪽 이름표 칸 폭($leftW) < 오른쪽 조언 칸($rightW)", leftW < rightW)
        assertEquals("왼쪽 칸은 84dp", (84 * activity.resources.displayMetrics.density).toInt(), leftW)
    }

    private fun findText(root: View, text: String): TextView? {
        if (root is TextView && root.text.toString() == text) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findText(root.getChildAt(i), text)?.let { return it }
            }
        }
        return null
    }

    private fun findRowWith(root: View, needle: String): LinearLayout? {
        if (root is LinearLayout && root.isClickable && texts(root).any { it == needle }) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findRowWith(root.getChildAt(i), needle)?.let { return it }
            }
        }
        return null
    }
}
