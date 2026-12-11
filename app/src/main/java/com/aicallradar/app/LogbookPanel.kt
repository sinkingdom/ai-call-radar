package com.aicallradar.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.aicallradar.app.data.AiBadge
import com.aicallradar.app.data.AppTotal
import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.CallType
import com.aicallradar.app.data.DayAnalysis
import com.aicallradar.app.data.DrivingLogRepository
import com.aicallradar.app.data.LogbookAnalysis
import com.aicallradar.app.data.Money
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.ReturnCatalog
import com.aicallradar.app.data.ReturnGuide
import com.aicallradar.app.data.RideEntry
import com.aicallradar.app.data.RidePayment
import com.aicallradar.app.data.RideRules
import com.aicallradar.app.data.RideTotals
import com.aicallradar.app.data.RunStyle
import com.aicallradar.app.data.ShiftClock
import com.aicallradar.app.data.ShiftCompare
import com.aicallradar.app.data.ShiftStats
import com.aicallradar.app.data.ZoneLocator
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 운행일지(가계부) 화면 — 오전 08:00 기준 하루 정산(카카오와 동일), 6칸 격자 운행 표, 콜마다 AI 분석 칸,
 * 맨 아래 AI 종합 분석표, 월별 달력, 앱별 비교, 3초 수정.
 *
 * 웹(`ai-call-radar-android/web/index.html`)의 운행일지 v1.0.13~ 구성을 네이티브로 옮긴 화면이다.
 * 모든 값은 기기 안의 [DrivingLogRepository] 에서만 오고, 분석은 [LogbookAnalysis] 가 계산한다
 * (서버·API 를 쓰지 않으므로 토큰·크레딧 0원). 화면은 [refreshAll] 로 다시 그린다.
 */
class LogbookPanel(private val activity: Activity) {

    private val wonFmt = NumberFormat.getNumberInstance(Locale.KOREA)
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.KOREA)
    private val dayFmt = SimpleDateFormat("MM/dd E", Locale.KOREA)

    private lateinit var tvShift: TextView
    private lateinit var tvNet: TextView
    private lateinit var tvCount: TextView
    private lateinit var tvTime: TextView
    private lateinit var tvWait: TextView
    private lateinit var tvDist: TextView
    private lateinit var tvVs: TextView
    private lateinit var tvFare: TextView
    private lateinit var tvFees: TextView
    private lateinit var tvTransit: TextView
    private lateinit var tvHint: TextView
    private lateinit var appCompare: LinearLayout
    private lateinit var tvMonth: TextView
    private lateinit var btnPrevMonth: TextView
    private lateinit var btnNextMonth: TextView
    private lateinit var weekdays: LinearLayout
    private lateinit var calendar: LinearLayout
    private lateinit var tvCalLegend: TextView
    private lateinit var tvLogFilter: TextView
    private lateinit var btnClearFilter: TextView
    private lateinit var logStyleHost: LinearLayout
    private lateinit var logStyleCut: TextView
    private lateinit var logTableFrame: LinearLayout
    private lateinit var logTableHost: LinearLayout
    private lateinit var tvLogTableHint: TextView
    private lateinit var logSummaryHost: LinearLayout
    private lateinit var tvLogEmpty: TextView
    private lateinit var btnAddRide: TextView
    private lateinit var etInsurance: EditText
    private lateinit var btnSaveInsurance: TextView
    private lateinit var swLogAuto: Switch
    private lateinit var tvRules: TextView

    private var monthKey: String = ShiftClock.monthKey(ShiftClock.shiftDate(System.currentTimeMillis()))
    /** 달력에서 고른 근무일. null 이면 오늘(오늘 기록이 없으면 가장 최근 근무일). */
    private var viewDate: String? = null
    private var style: RunStyle = RunStyle.MIX
    private var lastVersion = Long.MIN_VALUE
    private var lastRides: List<RideEntry> = emptyList()
    private var lastAnalysis: DayAnalysis? = null

    /** 표 열 폭(dp) — 머리글과 모든 행이 같은 값을 써서 세로선이 맞는다. 0 은 남는 폭(출발→도착). */
    private val colNo = 26
    private val colMove = 40
    private val colRun = 40
    private val colWait = 34
    private val colAmt = 60

    private val ctx: Context get() = activity

    // ------------------------------------------------------------------ setup

    fun setup() {
        bind()
        buildWeekdayHeader()
        wire()
        style = Prefs.runStyle(ctx)
        buildStyleChips()
        setupReturnCard()
        etInsurance.setText(Prefs.insurancePerRide(ctx).toString())
        swLogAuto.isChecked = Prefs.logbookEnabled(ctx)
        refreshAll(force = true)
    }

    /** 화면을 다시 그린다. 데이터가 그대로면(버전 같음) 건너뛴다. */
    fun refreshAll(force: Boolean = false) {
        if (!::tvNet.isInitialized) return
        val version = DrivingLogRepository.version
        if (!force && version == lastVersion) return
        lastVersion = version

        val all = DrivingLogRepository.entries(ctx)
        val today = ShiftClock.shiftDate(System.currentTimeMillis())
        val view = viewDate
            ?: if (all.any { it.shiftDate == today }) today
            else all.maxOfOrNull { it.shiftDate } ?: today
        val rides = all.filter { it.shiftDate == view }.sortedBy { it.acceptedAt }
        val analysis = LogbookAnalysis.analyze(rides, style)
        lastRides = rides
        lastAnalysis = analysis

        renderHero(all, view, rides, analysis)
        syncStyleChips()
        renderStyleCut()
        renderTable(rides, analysis)
        renderSummaryTable(view, analysis)
        renderApps(rides)
        renderCalendar(all)
        renderFilterLine(view, rides)
        if (returnSummary != null) renderReturn()
    }

    private fun bind() {
        tvShift = activity.findViewById(R.id.tvLogShift)
        tvNet = activity.findViewById(R.id.tvLogNet)
        tvCount = activity.findViewById(R.id.tvLogCount)
        tvTime = activity.findViewById(R.id.tvLogTime)
        tvWait = activity.findViewById(R.id.tvLogWait)
        tvDist = activity.findViewById(R.id.tvLogDist)
        tvVs = activity.findViewById(R.id.tvLogVs)
        tvFare = activity.findViewById(R.id.tvLogFare)
        tvFees = activity.findViewById(R.id.tvLogFees)
        tvTransit = activity.findViewById(R.id.tvLogTransit)
        tvHint = activity.findViewById(R.id.tvLogHint)
        appCompare = activity.findViewById(R.id.logAppCompare)
        tvMonth = activity.findViewById(R.id.tvMonth)
        btnPrevMonth = activity.findViewById(R.id.btnPrevMonth)
        btnNextMonth = activity.findViewById(R.id.btnNextMonth)
        weekdays = activity.findViewById(R.id.logWeekdays)
        calendar = activity.findViewById(R.id.logCalendar)
        tvCalLegend = activity.findViewById(R.id.tvCalLegend)
        tvLogFilter = activity.findViewById(R.id.tvLogFilter)
        btnClearFilter = activity.findViewById(R.id.btnClearFilter)
        logStyleHost = activity.findViewById(R.id.logStyleHost)
        logStyleCut = activity.findViewById(R.id.logStyleCut)
        logTableFrame = activity.findViewById(R.id.logTableFrame)
        logTableHost = activity.findViewById(R.id.logTableHost)
        tvLogTableHint = activity.findViewById(R.id.tvLogTableHint)
        logSummaryHost = activity.findViewById(R.id.logSummaryHost)
        tvLogEmpty = activity.findViewById(R.id.tvLogEmpty)
        btnAddRide = activity.findViewById(R.id.btnAddRide)
        etInsurance = activity.findViewById(R.id.etLogInsurance)
        btnSaveInsurance = activity.findViewById(R.id.btnSaveInsurance)
        swLogAuto = activity.findViewById(R.id.swLogAuto)
        tvRules = activity.findViewById(R.id.tvLogRules)
    }

    private fun wire() {
        btnPrevMonth.setOnClickListener { monthKey = ShiftClock.addMonth(monthKey, -1); refreshAll(force = true) }
        btnNextMonth.setOnClickListener { monthKey = ShiftClock.addMonth(monthKey, 1); refreshAll(force = true) }
        btnClearFilter.setOnClickListener { viewDate = null; refreshAll(force = true) }
        btnAddRide.setOnClickListener { openManualDialog() }
        tvRules.text = "기본 수수료 · " + RideRules.SUMMARY
        btnSaveInsurance.setOnClickListener {
            val value = etInsurance.text.toString().trim().replace(",", "").toIntOrNull() ?: 0
            Prefs.setInsurancePerRide(ctx, value)
            etInsurance.setText(Prefs.insurancePerRide(ctx).toString())
            toast("건당 보험료 " + won(Prefs.insurancePerRide(ctx)) + " 저장했습니다")
        }
        swLogAuto.setOnCheckedChangeListener { _, checked ->
            Prefs.setLogbookEnabled(ctx, checked)
        }
    }

    private fun buildWeekdayHeader() {
        weekdays.removeAllViews()
        val names = listOf("일", "월", "화", "수", "목", "금", "토")
        for ((i, name) in names.withIndex()) {
            val tv = TextView(ctx)
            tv.text = name
            tv.textSize = 10f
            tv.gravity = Gravity.CENTER
            tv.setTextColor(color(if (i == 0) R.color.hot else R.color.muted))
            weekdays.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    // --------------------------------------------------------------- summary

    private fun renderHero(all: List<RideEntry>, view: String, rides: List<RideEntry>, an: DayAnalysis) {
        val today = ShiftClock.shiftDate(System.currentTimeMillis())
        val totals = RideTotals.of(rides)
        val s = ShiftStats.of(rides)

        tvShift.text = ShiftClock.label(view) + if (view == today) " 기준 오늘" else " 기준"
        tvNet.text = won(totals.net)
        tvCount.text = totals.count.toString() + "건"
        tvTime.text = "콜 " + totals.count + "건 · 근무 " + hm(s.workMin) + " · 시간당 " + won(s.perHour)
        tvWait.text = "총 대기 " + s.waitMin + "분 · 운행 " + s.rideMin + "분"
        tvDist.text = "운행 " + km(s.rideKm) + " · 배정후이동 " + km(s.pickupKm) + " · 자리이동 " + km(s.idleKm)
        tvFare.text = "총 요금 " + won(totals.fare) + if (totals.excludedCount > 0) " · 제외 " + totals.excludedCount + "건" else ""
        tvFees.text = "수수료 " + won(totals.commission) + " · 보험료 " + won(totals.insurance)
        tvTransit.text = "교통비 " + won(totals.transit) + " · 팁·경유 +" + won(totals.tip + totals.stopover)
        tvHint.text = if (totals.count == 0) {
            "기사 앱에서 콜을 수락하면 배정 완료 화면을 읽어 자동으로 쏙니다. 콜을 잡은 시각 · 운행 시작 · 운행 완료까지 저절로 기록됩니다."
        } else {
            "콜 " + totals.count + "건 평균 순수익 " + won(totals.net / totals.count) +
                (if (an.warn.isNotBlank()) " · " + an.warn else "")
        }
        renderVs(all, view, totals.net)
    }

    /** 어제(직전 근무일) '같은 시각까지'와 견준다 — 오늘이 아니면 그날 전체와 견준다. */
    private fun renderVs(all: List<RideEntry>, view: String, net: Int) {
        val vs = LogbookAnalysis.compareToPrevious(all, view, net)
        if (vs.previousShift == null || !vs.previousHadRides) {
            tvVs.text = "비교할 이전 근무일이 없습니다 — 하루 지나면 '어제 같은 시각' 비교가 나옵니다"
            tvVs.setTextColor(color(R.color.muted))
            return
        }
        if (vs.previousNet == 0 && net == 0) {
            tvVs.text = "어제 같은 시각과 달리 아직 기록이 없습니다"
            tvVs.setTextColor(color(R.color.muted))
            return
        }
        val arrow = if (vs.diff >= 0) "▲" else "▼"
        tvVs.text = "어제 같은 시각 대비 " + (if (vs.diff >= 0) "+" else "-") +
            wonFmt.format(Math.abs(vs.diff)) + "원 " + arrow + " · 어제 " + won(vs.previousNet)
        tvVs.setTextColor(color(if (vs.diff >= 0) R.color.good else R.color.hot))
    }

    // --------------------------------------------------------- style chips

    /** 칩 하나를 이루는 뷰 — 강조를 다시 칠하려고 들고 있는다. */
    private class StyleChipView(
        val style: RunStyle,
        val root: LinearLayout,
        val name: TextView,
        val desc: TextView
    )

    private val styleChips = mutableListOf<StyleChipView>()

    private fun buildStyleChips() {
        logStyleHost.removeAllViews()
        styleChips.clear()
        for (st in RunStyle.values()) {
            val chip = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(6), dp(2), dp(5))
                isClickable = true
                setOnClickListener { selectStyle(st) }
            }
            chip.addView(TextView(ctx).apply {
                text = st.emoji
                textSize = 14f
                gravity = Gravity.CENTER
            })
            val name = TextView(ctx).apply {
                text = st.shortName
                textSize = 10f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
            }
            val desc = TextView(ctx).apply {
                text = st.desc
                textSize = 8.5f
                gravity = Gravity.CENTER
            }
            chip.addView(name)
            chip.addView(desc)
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            if (st != RunStyle.values().first()) lp.marginStart = dp(5)
            logStyleHost.addView(chip, lp)
            styleChips.add(StyleChipView(st, chip, name, desc))
        }
        syncStyleChips()
    }

    /**
     * 스타일을 고른다 — 기기에 저장하고, 강조를 이 칩으로 옮긴 뒤 분석을 다시 계산한다.
     * 칩을 눌러도 파란 테두리가 처음 고른 칩에 붙어 있던 원인은, 칩을 setup() 에서 한 번만 만들고
     * 강조를 다시 칠하는 곳이 없었기 때문이다(v1.0.23 수정).
     */
    private fun selectStyle(st: RunStyle) {
        if (style == st) {
            syncStyleChips()
            return
        }
        style = st
        Prefs.setRunStyle(ctx, st)
        syncStyleChips()
        refreshAll(force = true)
    }

    /** 지금 고른 스타일만 파란 테두리(bg_style_on)·파란 글자로 칠한다. */
    private fun syncStyleChips() {
        if (styleChips.isEmpty()) return
        for (chip in styleChips) {
            val on = chip.style == style
            chip.root.background = activity.getDrawable(if (on) R.drawable.bg_style_on else R.drawable.bg_style_off)
            chip.root.isSelected = on
            chip.root.contentDescription = chip.style.full + " 기준" + if (on) ", 선택됨" else ""
            val tint = color(if (on) R.color.accent else R.color.muted)
            chip.name.setTextColor(tint)
            chip.desc.setTextColor(tint)
            chip.desc.alpha = if (on) 1f else 0.8f
        }
    }

    private fun renderStyleCut() {
        logStyleCut.text = style.cut
    }

    // ---------------------------------------------------------------- 격자 표

    /**
     * 6칸 격자 표 — `# | 출발→도착 | 이동 | 운행 | 대기 | 금액`.
     * 칸 사이는 1dp 세로선, 행 사이는 1dp 가로선으로 딱딱 나뉜다.
     * 각 콜 바로 아래에 2칸짜리 `🤖 AI 분석` 행(왼쪽 이름표+배지, 오른쪽 조언 한 문장)을 붙인다.
     */
    private fun renderTable(rides: List<RideEntry>, an: DayAnalysis) {
        logTableHost.removeAllViews()
        tvLogEmpty.visibility = if (rides.isEmpty()) View.VISIBLE else View.GONE
        logTableFrame.visibility = if (rides.isEmpty()) View.GONE else View.VISIBLE
        if (rides.isEmpty()) {
            tvLogTableHint.text = "대기 = 앞 콜 완료 → 이 콜 배정"
            return
        }

        logTableHost.addView(headerRow())
        val waits = LogbookAnalysis.waitsOf(rides)

        rides.forEachIndexed { i, e ->
            val wait = waits[i]
            val alt = if (i % 2 == 1) color(R.color.surface2) else null
            logTableHost.addView(callRow(i + 1, e, wait, an, alt))
            logTableHost.addView(aiRow(e, an, i))
        }

        val totals = RideTotals.of(rides)
        val s = ShiftStats.of(rides)
        logTableHost.addView(
            totalsRow(
                text = "합계 " + totals.count + "건\n대기 합계",
                move = s.moveMin.toString() + "분",
                moveSub = km(s.pickupKm),
                run = s.rideMin.toString() + "분",
                runSub = "",
                wait = s.waitMin.toString() + "분",
                amount = won(totals.fare)
            )
        )
        tvLogTableHint.text = "합계 " + totals.count + "건 · 대기 " + s.waitMin + "분 · 순수익 " + won(totals.net)
    }

    private fun headerRow(): LinearLayout {
        val fill = color(R.color.surface2)
        val no = headCell("#", colNo, Gravity.CENTER)
        val route = headCell("출발 → 도착", 0, Gravity.START)
        val move = headCell("이동", colMove, Gravity.CENTER)
        val run = headCell("운행", colRun, Gravity.CENTER)
        val wait = headCell("대기", colWait, Gravity.CENTER)
        val amount = headCell("금액", colAmt, Gravity.CENTER)
        return gridRow(listOf(no to colNo, route to 0, move to colMove, run to colRun, wait to colWait, amount to colAmt), fill)
    }

    private fun headCell(text: String, width: Int, gravity: Int): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 8.5f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(color(R.color.muted))
        this.gravity = gravity or Gravity.CENTER_VERTICAL
        setPadding(dp(3), dp(5), dp(3), dp(5))
        maxLines = 2
    }

    private fun callRow(index: Int, e: RideEntry, wait: Int?, an: DayAnalysis, fill: Int?): LinearLayout {
        val noCell = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(1), dp(6), dp(1), dp(6))
            addView(TextView(ctx).apply {
                text = index.toString()
                textSize = 9.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(color(R.color.accent))
                background = activity.getDrawable(R.drawable.bg_chip_on)
                minWidth = dp(20)
                setPadding(dp(4), dp(1), dp(4), dp(1))
            })
        }

        val route = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(5), dp(5), dp(3), dp(5))
            addView(TextView(ctx).apply {
                text = e.origin.ifBlank { "출발지 ?" } + " → " + e.destination.ifBlank { "도착지 ?" }
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(color(if (e.excluded) R.color.muted else R.color.text))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            val meta = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(2), 0, 0)
            }
            meta.addView(TextView(ctx).apply {
                text = e.appLabel()
                textSize = 8.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(color(R.color.accent))
                setPadding(0, 0, dp(4), 0)
            })
            if (e.grade.isNotBlank()) {
                meta.addView(TextView(ctx).apply {
                    text = e.gradeLabel()
                    textSize = 8.5f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(color(gradeColor(e.grade)))
                    setPadding(0, 0, dp(4), 0)
                })
            }
            meta.addView(TextView(ctx).apply {
                text = timeFmt.format(Date(e.acceptedAt))
                textSize = 8.5f
                setTextColor(color(R.color.muted))
            })
            addView(meta)
        }

        val move = numberCell(e.moveMin, e.pickupDistM?.takeIf { it > 0 }?.let { LogbookAnalysis.fmtM(it) })
        val run = numberCell(e.rideMin, e.rideDistKm?.takeIf { it > 0 }?.let { String.format(Locale.KOREA, "%.1f", it) + "km" })
        val waitCell = numberCell(wait, null)

        val amount = TextView(ctx).apply {
            text = if (e.excluded) "제외" else Money.text(e.app, e.net, e.payment == RidePayment.CASH)
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(color(if (e.excluded) R.color.muted else R.color.good))
            setPadding(dp(2), dp(6), dp(2), dp(6))
        }

        val row = gridRow(
            listOf(noCell to colNo, route to 0, move to colMove, run to colRun, waitCell to colWait, amount to colAmt),
            fill
        )
        row.isClickable = true
        row.setOnClickListener { openEditDialog(e) }
        return row
    }

    /** 숫자 칸 — 큰 숫자(분) 아래에 작은 단위 값(km·m). 없으면 `—`. */
    private fun numberCell(min: Int?, sub: String?): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(2), dp(6), dp(2), dp(6))
        if (min != null) {
            addView(TextView(ctx).apply {
                text = min.toString() + "분"
                textSize = 10.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(color(R.color.text))
                maxLines = 1
            })
            if (sub != null) {
                addView(TextView(ctx).apply {
                    text = sub
                    textSize = 7.5f
                    gravity = Gravity.CENTER
                    setTextColor(color(R.color.muted))
                    maxLines = 1
                })
            }
        } else {
            addView(TextView(ctx).apply {
                text = "—"
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(color(R.color.muted))
            })
        }
    }

    /** 콜 바로 아래 2칸 — 왼쪽 `🤖 AI 분석` + 상태 배지, 오른쪽 조언 한 문장. */
    private fun aiRow(e: RideEntry, an: DayAnalysis, index: Int): LinearLayout {
        val advice = an.rows.getOrNull(index)
        val left = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(5), dp(5), dp(5), dp(5))
            addView(TextView(ctx).apply {
                text = "🤖 AI 분석"
                textSize = 8.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(color(R.color.accent))
            })
            addView(TextView(ctx).apply {
                val badge = advice?.badge
                text = badge?.label ?: (if (e.excluded) "집계 제외" else "집계 전")
                textSize = 8f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(color(badgeColor(badge)))
                setPadding(0, dp(2), 0, 0)
            })
        }
        val right = TextView(ctx).apply {
            text = emphasize(advice?.advice ?: "시간·거리를 넣으면 이 콜의 회전·분당 분석이 채워집니다.")
            textSize = 10f
            setTextColor(color(R.color.text))
            setPadding(dp(7), dp(5), dp(6), dp(5))
            setLineSpacing(dp(1).toFloat(), 1f)
        }
        val row = gridRow(listOf(left to 84, right to 0), color(R.color.ai_cell))
        row.isClickable = true
        row.setOnClickListener { openEditDialog(e) }
        return row
    }

    private fun badgeColor(badge: AiBadge?): Int = when (badge?.kind) {
        AiBadge.QUICK -> R.color.warn
        AiBadge.WAIT -> R.color.warn
        AiBadge.MOVE -> R.color.hot
        AiBadge.GOOD -> R.color.good
        else -> R.color.muted
    }

    private fun totalsRow(
        text: String,
        move: String,
        moveSub: String,
        run: String,
        runSub: String,
        wait: String,
        amount: String
    ): LinearLayout {
        val fill = 0xFF12303F.toInt()
        val first = TextView(ctx).apply {
            this.text = text
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(color(R.color.accent))
            setPadding(dp(6), dp(7), dp(4), dp(7))
            setLineSpacing(dp(1).toFloat(), 1f)
        }
        val moveCell = TextView(ctx).apply {
            this.text = move + if (moveSub.isNotBlank()) "\n" + moveSub else ""
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(color(R.color.text))
            setPadding(dp(2), dp(7), dp(2), dp(7))
        }
        val runCell = TextView(ctx).apply {
            this.text = run + if (runSub.isNotBlank()) "\n" + runSub else ""
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(color(R.color.text))
            setPadding(dp(2), dp(7), dp(2), dp(7))
        }
        val waitCell = TextView(ctx).apply {
            this.text = wait
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(color(R.color.text))
            setPadding(dp(2), dp(7), dp(2), dp(7))
        }
        val amountCell = TextView(ctx).apply {
            this.text = amount
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(color(R.color.good))
            setPadding(dp(2), dp(7), dp(2), dp(7))
        }
        return gridRow(
            listOf(first to 0, moveCell to colMove, runCell to colRun, waitCell to colWait, amountCell to colAmt),
            fill,
            bottom = false
        )
    }

    // ------------------------------------------------------- AI 종합 분석표

    /** 표 맨 아래 `📊 종합 분석표` — 칸선으로 나눈 이름표/설명 5줄. */
    private fun renderSummaryTable(view: String, an: DayAnalysis) {
        logSummaryHost.removeAllViews()
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = activity.getDrawable(R.drawable.bg_table)
        }
        box.addView(TextView(ctx).apply {
            text = emphasize("📊 종합 분석표  " + an.style.full + " 기준 · " + dayLabel(view), R.color.accent)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(color(R.color.accent))
            setPadding(dp(9), dp(7), dp(9), dp(7))
            setBackgroundColor(0xFF12303F.toInt())
        })

        val rows = LogbookAnalysis.summaryRows(an, dayLabel(view))
        rows.forEachIndexed { i, r ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(TextView(ctx).apply {
                text = r.key
                textSize = 9f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(color(R.color.accent))
                setPadding(dp(7), dp(6), dp(5), dp(6))
                background = activity.getDrawable(R.drawable.bg_sum_key)
            }, LinearLayout.LayoutParams(dp(66), ViewGroup.LayoutParams.WRAP_CONTENT))
            row.addView(TextView(ctx).apply {
                text = emphasize(r.body)
                textSize = 9.5f
                setTextColor(color(R.color.text))
                setPadding(dp(7), dp(6), dp(7), dp(6))
                setLineSpacing(dp(1).toFloat(), 1f)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val last = i == rows.size - 1
            row.background = cellBg(null, right = false, bottom = !last)
            box.addView(row)
        }
        logSummaryHost.addView(box)
    }

    private fun renderFilterLine(view: String, rides: List<RideEntry>) {
        val today = ShiftClock.shiftDate(System.currentTimeMillis())
        val totals = RideTotals.of(rides)
        tvLogFilter.text = (if (view == today) "오늘" else "근무일") + " · " + dayLabel(view) +
            " · " + totals.count + "건 · 순수익 " + won(totals.net)
        btnClearFilter.visibility = if (viewDate != null) View.VISIBLE else View.GONE
    }

    /** `12/10 (목)` — 근무일 머리표. */
    private fun dayLabel(dateKey: String): String {
        val f = SimpleDateFormat("yyyy-MM-dd", Locale.KOREA)
        val d = try {
            f.parse(dateKey)
        } catch (e: Exception) {
            null
        } ?: return dateKey
        val md = SimpleDateFormat("MM/dd", Locale.KOREA).format(d)
        val dow = arrayOf("일", "월", "화", "수", "목", "금", "토")[
            Calendar.getInstance().apply { time = d }.get(Calendar.DAY_OF_WEEK) - 1
        ]
        return "$md ($dow)"
    }

    // ------------------------------------------------------------- 격자 그리기

    /**
     * 한 행을 만든다. [cells] 는 (뷰, 폭dp) — 폭 0 은 남는 폭을 weight 로 나눠 갖는다.
     * 칸마다 오른쪽 1dp 세로선, 행마다 아래 1dp 가로선을 그려 표가 격자로 보이게 한다.
     */
    private fun gridRow(
        cells: List<Pair<View, Int>>,
        fill: Int?,
        bottom: Boolean = true
    ): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            gravity = Gravity.CENTER_VERTICAL
        }
        cells.forEachIndexed { i, (v, w) ->
            v.background = cellBg(fill, right = i < cells.size - 1, bottom = bottom)
            val lp = if (w <= 0) LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            else LinearLayout.LayoutParams(dp(w), ViewGroup.LayoutParams.WRAP_CONTENT)
            row.addView(v, lp)
        }
        return row
    }

    /** 칸 바탕 + 오른쪽/아래 1dp 선. */
    private fun cellBg(fill: Int?, right: Boolean, bottom: Boolean): Drawable {
        val layers = ArrayList<Drawable>(2)
        if (fill != null) layers.add(ColorDrawable(fill))
        layers.add(
            EdgeBorder(
                rightPx = if (right) dp(1).toFloat() else 0f,
                bottomPx = if (bottom) dp(1).toFloat() else 0f,
                colorInt = color(R.color.grid)
            )
        )
        return LayerDrawable(layers.toTypedArray())
    }

    /** 칸의 오른쪽·아래에만 1dp 선을 긋는 바탕 — 표의 격자선. */
    private class EdgeBorder(
        private val rightPx: Float,
        private val bottomPx: Float,
        private val colorInt: Int
    ) : Drawable() {
        private val paint = Paint().apply {
            isAntiAlias = false
            color = colorInt
            style = Paint.Style.FILL
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (rightPx > 0f) {
                canvas.drawRect(b.right - rightPx, b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), paint)
            }
            if (bottomPx > 0f) {
                canvas.drawRect(b.left.toFloat(), b.bottom - bottomPx, b.right.toFloat(), b.bottom.toFloat(), paint)
            }
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(cf: ColorFilter?) {
            paint.colorFilter = cf
        }

        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /** `**…**` 강조를 굵게 + 경고색으로 바꾼 문장. */
    private fun emphasize(text: String, boldColor: Int = R.color.warn): CharSequence {
        if (!text.contains("**")) return text
        val out = StringBuilder()
        val spans = ArrayList<IntArray>()
        var bold = false
        var open = 0
        var i = 0
        while (i < text.length) {
            if (i + 1 < text.length && text[i] == '*' && text[i + 1] == '*') {
                if (!bold) {
                    open = out.length
                    bold = true
                } else {
                    spans.add(intArrayOf(open, out.length))
                    bold = false
                }
                i += 2
            } else {
                out.append(text[i])
                i++
            }
        }
        if (bold) spans.add(intArrayOf(open, out.length))
        val sp = SpannableString(out)
        for (r in spans) {
            if (r[0] >= r[1]) continue
            sp.setSpan(StyleSpan(Typeface.BOLD), r[0], r[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sp.setSpan(ForegroundColorSpan(color(boldColor)), r[0], r[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sp
    }

    private fun density(): Float = activity.resources.displayMetrics.density

    // --------------------------------------------------------------- app compare

    private fun renderApps(todays: List<RideEntry>) {
        appCompare.removeAllViews()
        // 지금은 카카오T 한 앱만 쓴다 — 티맵·로지·콜마너 줄은 화면에서 뺀다.
        val totals: List<AppTotal> = AppTotal.of(todays).filter { it.app == CallApp.KAKAO.id }
        val max = totals.maxOfOrNull { it.net } ?: 0
        for (row in totals) {
            val line = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(5), 0, dp(5))
            }
            val name = TextView(ctx).apply {
                text = row.label()
                textSize = 12f
                setTextColor(color(if (row.count > 0) R.color.text else R.color.muted))
                typeface = Typeface.DEFAULT_BOLD
            }
            line.addView(name, LinearLayout.LayoutParams(dp(52), ViewGroup.LayoutParams.WRAP_CONTENT))

            val count = TextView(ctx).apply {
                text = row.count.toString() + "건"
                textSize = 11f
                setTextColor(color(R.color.muted))
            }
            line.addView(count, LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.WRAP_CONTENT))

            val barWrap = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                background = activity.getDrawable(R.drawable.bg_chip_off)
                setPadding(dp(1), dp(1), dp(1), dp(1))
            }
            val bar = View(ctx)
            bar.setBackgroundColor(color(if (row.count > 0) R.color.good else R.color.surface2))
            val weight = if (max <= 0) 1f else (row.net.toFloat() / max).coerceIn(0.02f, 1f)
            barWrap.addView(bar, LinearLayout.LayoutParams(0, dp(6), weight))
            val barParams = LinearLayout.LayoutParams(0, dp(8), 1f)
            barParams.marginEnd = dp(8)
            line.addView(barWrap, barParams)

            val net = TextView(ctx).apply {
                text = if (row.count > 0) won(row.net) else "-"
                textSize = 12f
                setTextColor(color(if (row.net > 0) R.color.good else R.color.muted))
                typeface = Typeface.DEFAULT_BOLD
            }
            line.addView(net, LinearLayout.LayoutParams(dp(74), ViewGroup.LayoutParams.WRAP_CONTENT))
            appCompare.addView(line)
        }
    }

    // -------------------------------------------------------------- calendar

    private fun renderCalendar(all: List<RideEntry>) {
        tvMonth.text = ShiftClock.monthLabel(monthKey)
        calendar.removeAllViews()

        val byDay = HashMap<String, MutableList<RideEntry>>()
        for (e in all) {
            if (ShiftClock.monthKey(e.shiftDate) != monthKey) continue
            byDay.getOrPut(e.shiftDate) { ArrayList() }.add(e)
        }

        val firstWeekday = ShiftClock.firstWeekday(monthKey)
        val days = ShiftClock.daysInMonth(monthKey)
        val todayKey = ShiftClock.shiftDate(System.currentTimeMillis())

        val currentView = viewDate ?: if (all.any { it.shiftDate == todayKey }) todayKey
        else all.maxOfOrNull { it.shiftDate } ?: todayKey

        var day = 1
        var row = newCalendarRow()
        for (i in 0 until firstWeekday) {
            row.addView(emptyCell(), cellParams())
        }
        var column = firstWeekday
        while (day <= days) {
            if (column == 7) {
                calendar.addView(row)
                row = newCalendarRow()
                column = 0
            }
            val dateKey = monthKey + "-" + String.format(Locale.KOREA, "%02d", day)
            row.addView(
                dayCell(dateKey, day, byDay[dateKey] ?: emptyList(), dateKey == todayKey, dateKey == currentView),
                cellParams()
            )
            day++
            column++
        }
        while (column in 1..6) {
            row.addView(emptyCell(), cellParams())
            column++
        }
        if (row.childCount > 0) calendar.addView(row)

        tvCalLegend.text = "칸의 작은 글씨는 '콜수·순수익'입니다. 날짜를 누르면 그 근무일 표로 바뀝니다."
    }

    private fun newCalendarRow(): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

    private fun cellParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

    private fun emptyCell(): View = View(ctx).apply {
        layoutParams = cellParams()
        minimumHeight = dp(38)
    }

    private fun dayCell(
        dateKey: String,
        day: Int,
        entries: List<RideEntry>,
        isToday: Boolean,
        selected: Boolean
    ): LinearLayout {
        val totals = RideTotals.of(entries)
        val cell = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(1), dp(3), dp(1), dp(3))
            minimumHeight = dp(40)
            background = activity.getDrawable(if (selected) R.drawable.bg_chip_on else R.drawable.bg_chip_off)
            isClickable = true
            setOnClickListener {
                viewDate = if (viewDate == dateKey) null else dateKey
                monthKey = ShiftClock.monthKey(dateKey)
                refreshAll(force = true)
            }
        }
        val dayView = TextView(ctx).apply {
            text = day.toString()
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(
                color(
                    when {
                        isToday -> R.color.accent
                        totals.count > 0 -> R.color.text
                        else -> R.color.muted
                    }
                )
            )
            typeface = Typeface.DEFAULT_BOLD
        }
        cell.addView(dayView)
        if (totals.count > 0) {
            val sub = TextView(ctx).apply {
                text = totals.count.toString() + "·" + shortWon(totals.net)
                textSize = 8f
                gravity = Gravity.CENTER
                setTextColor(color(if (totals.net >= 0) R.color.good else R.color.hot))
            }
            cell.addView(sub)
        }
        return cell
    }

    // --------------------------------------------------------------- dialogs

    private fun askAmount(title: String, initial: Int, onOk: (Int) -> Unit) {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(6), dp(18), 0)
        }
        val input = EditText(ctx).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "0"
            setText(if (initial > 0) initial.toString() else "")
            setTextColor(color(R.color.text))
        }
        box.addView(input)
        val dialog = AlertDialog.Builder(ctx)
            .setTitle(title)
            .setView(box)
            .setPositiveButton("저장", null)
            .setNegativeButton("취소", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = input.text.toString().trim().replace(",", "").toIntOrNull() ?: 0
                onOk(value.coerceAtLeast(0))
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun openEditDialog(entry: RideEntry) {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(6), dp(18), 0)
        }
        // 이 콜의 AI 코칭 한 줄 — 왜 배지가 붙었는지 여기서 바로 읽는다.
        val idx = lastRides.indexOfFirst { it.id == entry.id }
        lastAnalysis?.rows?.getOrNull(idx)?.let { row ->
            box.addView(TextView(ctx).apply {
                text = emphasize(row.coach)
                textSize = 11f
                setTextColor(color(R.color.text))
                setLineSpacing(dp(1).toFloat(), 1f)
                setPadding(0, 0, 0, dp(4))
            })
        }
        var grade = entry.grade
        gradePicker(box, entry.grade) { grade = it }
        val tip = numberField(box, "팁 (원)", entry.tip)
        val stopover = numberField(box, "경유비 (원)", entry.stopover)
        val transit = numberField(box, "교통비 (원)", entry.transit)
        val kind = textField(box, "교통수단 (셔틀·택시·버스·주차·식사)", entry.transitKind)
        val memo = textField(box, "메모", entry.memo)
        val exclude = CheckBox(ctx).apply {
            text = "배정취소·중복이라 순수익에서 빼기"
            isChecked = entry.excluded
            setTextColor(color(R.color.text))
            textSize = 12f
        }
        box.addView(exclude)

        val dialog = AlertDialog.Builder(ctx)
            .setTitle(entry.routeLabel())
            .setView(box)
            .setPositiveButton("저장", null)
            .setNeutralButton("삭제", null)
            .setNegativeButton("닫기", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                save(
                    entry.copy(
                        grade = grade,
                        tip = tip.text.toString().toIntOrNull() ?: 0,
                        stopover = stopover.text.toString().toIntOrNull() ?: 0,
                        transit = transit.text.toString().toIntOrNull() ?: 0,
                        transitKind = kind.text.toString().trim(),
                        memo = memo.text.toString().trim(),
                        excluded = exclude.isChecked
                    )
                )
                dialog.dismiss()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                dialog.dismiss()
                confirmDelete(entry)
            }
        }
        dialog.show()
    }

    private fun openManualDialog() {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(6), dp(18), 0)
        }
        val app = CallApp.KAKAO.id
        var payment = RidePayment.PREPAID
        var grade = CallType.NORMAL.id

        val payRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        box.addView(labelView("결제"))
        val payChips = ArrayList<TextView>()
        for (p in listOf(RidePayment.PREPAID, RidePayment.CASH)) {
            val chip = dialogChip(RidePayment.label(p), p == payment) {
                payment = p
                for (c in payChips) c.setTextColor(color(R.color.muted))
                payChips.firstOrNull { it.text == RidePayment.label(p) }?.setTextColor(color(R.color.accent))
            }
            payChips.add(chip)
            payRow.addView(chip)
        }
        box.addView(payRow)

        gradePicker(box, grade) { grade = it }

        val origin = textField(box, "출발지", "")
        val destination = textField(box, "도착지", "")
        val fare = numberField(box, "요금 (원)", 0)
        val tip = numberField(box, "팁 (원)", 0)
        val transit = numberField(box, "교통비 (원)", 0)

        val dialog = AlertDialog.Builder(ctx)
            .setTitle("운행 직접 입력")
            .setView(box)
            .setPositiveButton("저장", null)
            .setNegativeButton("취소", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val now = System.currentTimeMillis()
                val fareValue = fare.text.toString().toIntOrNull() ?: 0
                if (fareValue <= 0) {
                    toast("요금을 넣어 주세요")
                    return@setOnClickListener
                }
                val entry = RideEntry(
                    id = "ride-manual-" + now,
                    acceptedAt = now,
                    app = app,
                    origin = origin.text.toString().trim(),
                    destination = destination.text.toString().trim(),
                    fare = fareValue,
                    payment = payment,
                    commissionPct = RideRules.commissionPct(app, payment),
                    insurance = Prefs.insurancePerRide(ctx),
                    tip = tip.text.toString().toIntOrNull() ?: 0,
                    transit = transit.text.toString().toIntOrNull() ?: 0,
                    auto = false,
                    grade = grade
                )
                DrivingLogRepository.appendIfNew(ctx, entry)
                viewDate = ShiftClock.shiftDate(now)
                refreshAll(force = true)
                toast("운행 1건을 넣었습니다 · 순수익 " + won(entry.net))
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    /**
     * 콜 등급 고르기 — 일반·제휴·추천·프리미엄 (+ 저단가·귀가지원·법인).
     * 직접 입력하거나 고칠 때 등급을 정하면 표에서 등급 배지와 등급별 효율에 같이 쓰인다.
     */
    private fun gradePicker(parent: LinearLayout, initial: String, onChange: (String) -> Unit) {
        parent.addView(labelView("콜 등급"))
        val flow = FlowLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            rowGap = dp(4)
        }
        val grades = listOf(
            CallType.NORMAL, CallType.PARTNER, CallType.REC, CallType.VIP,
            CallType.LOW, CallType.HOME, CallType.CORP
        )
        val picked = initial.ifBlank { CallType.NORMAL.id }
        val chips = ArrayList<Pair<TextView, String>>()
        for (g in grades) {
            val chip = TextView(ctx).apply {
                text = g.labelFor(CallApp.KAKAO.id)
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(10), dp(5), dp(10), dp(5))
                background = activity.getDrawable(R.drawable.bg_chip_off)
                isClickable = true
                setTextColor(color(if (g.id == picked) gradeColor(g.id) else R.color.muted))
            }
            chip.setOnClickListener {
                for ((c, id) in chips) c.setTextColor(color(if (id == g.id) gradeColor(id) else R.color.muted))
                onChange(g.id)
            }
            chips.add(chip to g.id)
            flow.addView(chip)
        }
        parent.addView(flow)
    }

    private fun labelView(text: String): TextView =
        TextView(ctx).apply {
            this.text = text
            textSize = 11f
            setTextColor(color(R.color.muted))
            setPadding(0, dp(8), 0, dp(2))
        }

    private fun numberField(parent: LinearLayout, hint: String, initial: Int): EditText {
        parent.addView(labelView(hint))
        val input = EditText(ctx).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            this.hint = "0"
            setText(if (initial > 0) initial.toString() else "")
            setTextColor(color(R.color.text))
            textSize = 13f
        }
        parent.addView(input)
        return input
    }

    private fun textField(parent: LinearLayout, hint: String, initial: String): EditText {
        parent.addView(labelView(hint))
        val input = EditText(ctx).apply {
            inputType = InputType.TYPE_CLASS_TEXT
            this.hint = hint
            setText(initial)
            setTextColor(color(R.color.text))
            textSize = 13f
        }
        parent.addView(input)
        return input
    }

    private fun dialogChip(label: String, selected: Boolean, onPick: () -> Unit): TextView =
        TextView(ctx).apply {
            text = label
            textSize = 12f
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setTextColor(color(if (selected) R.color.accent else R.color.muted))
            background = activity.getDrawable(R.drawable.bg_chip_off)
            isClickable = true
            val p = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            p.marginEnd = dp(6)
            layoutParams = p
            setOnClickListener { onPick() }
        }

    private fun save(entry: RideEntry) {
        DrivingLogRepository.update(ctx, entry)
        refreshAll(force = true)
        toast("저장했습니다 · 순수익 " + rideMoney(entry, entry.net))
    }

    private fun confirmDelete(entry: RideEntry) {
        AlertDialog.Builder(ctx)
            .setTitle("운행 삭제")
            .setMessage(entry.routeLabel() + " · " + rideMoney(entry, entry.fare) + "\n이 기록을 지울까요?")
            .setPositiveButton("삭제") { _, _ ->
                DrivingLogRepository.delete(ctx, entry.id)
                refreshAll(force = true)
                toast("삭제했습니다")
            }
            .setNegativeButton("취소", null)
            .show()
    }

    // --------------------------------------------------------------- helpers

    private fun quickChip(label: String, onClick: () -> Unit): TextView =
        TextView(ctx).apply {
            text = label
            textSize = 10f
            setTextColor(color(R.color.text))
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = activity.getDrawable(R.drawable.bg_card)
            isClickable = true
            setOnClickListener { onClick() }
            val p = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            p.marginEnd = dp(5)
            layoutParams = p
        }

    private fun won(value: Int): String = wonFmt.format(value) + "원"

    /** 운행 한 건의 금액 — 그 콜을 받은 앱의 단위(카카오T·티맵 P / 콜마너·로지 원). */
    private fun rideMoney(entry: RideEntry, value: Int): String =
        Money.text(entry.app, value, entry.payment == RidePayment.CASH)

    /** 분 → `11시간 42분` */
    private fun hm(minutes: Int): String = LogbookAnalysis.hm(minutes)

    /** km → `168.1km` */
    private fun km(value: Double): String = String.format(Locale.KOREA, "%.1f", value) + "km"

    private fun shortWon(value: Int): String = when {
        value == 0 -> "0"
        value >= 10000 -> (value / 10000).toString() + "만"
        value <= -10000 -> (value / 10000).toString() + "만"
        else -> (value / 1000).toString() + "천"
    }

    private fun color(res: Int): Int = activity.getColor(res)

    /** 등급 색 — 프리미엄 금·추천가 빨강·일반 초록·제휴 흰색·귀가지원 연한 파랑·법인 파랑. */
    private fun gradeColor(grade: String): Int = when (grade) {
        CallType.VIP.id -> R.color.grade_vip
        CallType.REC.id -> R.color.grade_rec
        CallType.PARTNER.id -> R.color.grade_partner
        CallType.LOW.id -> R.color.grade_low
        CallType.HOME.id -> R.color.grade_home
        CallType.CORP.id -> R.color.grade_corp
        else -> R.color.grade_normal
    }

    private fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density).toInt()

    private fun toast(message: String) {
        Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
    }

    /** 플로팅 바 등에서 다시 그릴 때 쓰는 마지막 분석 결과(테스트·다른 화면 공유용). */
    fun lastAnalysisOrNull(): DayAnalysis? = lastAnalysis

    // ==================================================== 복귀 교통편 (v1.0.15)

    private var returnHost: LinearLayout? = null
    private var returnBody: LinearLayout? = null
    private var returnSummary: TextView? = null
    private var returnArrow: TextView? = null
    private var returnRegionChips: FlowLayout? = null
    private var returnSpotChips: FlowLayout? = null
    private var returnRegionLabel: TextView? = null
    private var returnDest: TextView? = null
    private var returnList: LinearLayout? = null
    private var returnExpanded = false
    /** 화면에서 마지막으로 고른 거점 key — 없으면 지금 위치에서 가장 가까운 거점이 기본. */
    private var returnPickKey: String? = null
    private var returnResult: ReturnGuide.Result? = null

    /** 운행일지 맨 위 복귀 교통편 카드를 만든다(접힌 채로 시작). */
    private fun setupReturnCard() {
        val host = activity.findViewById<LinearLayout>(R.id.returnCardHost) ?: return
        returnHost = host
        host.removeAllViews()

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = activity.getDrawable(R.drawable.bg_card)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }

        val head = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
        }
        head.addView(labelView("🚌 복귀 교통편").apply {
            setTextColor(color(R.color.text))
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
        })
        returnSummary = labelView("위치 확인 중…").apply {
            setTextColor(color(R.color.muted))
            textSize = 10.5f
            gravity = Gravity.END
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        head.addView(returnSummary)
        returnArrow = labelView("▾").apply {
            setTextColor(color(R.color.accent))
            textSize = 11f
            setPadding(dp(6), 0, 0, 0)
        }
        head.addView(returnArrow)
        head.setOnClickListener { toggleReturnCard() }
        card.addView(head)

        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(8), 0, 0)
        }
        returnBody = body
        returnRegionChips = FlowLayout(ctx).apply { rowGap = dp(4) }
        body.addView(sectionLabel("권역 — 지금 있는 곳에서 가장 가까운 권역부터"))
        body.addView(returnRegionChips)
        returnRegionLabel = sectionLabel("거점 — 가나다 순")
        body.addView(returnRegionLabel)
        returnSpotChips = FlowLayout(ctx).apply { rowGap = dp(4) }
        body.addView(returnSpotChips)
        returnDest = labelView("").apply {
            textSize = 12f
            setPadding(0, dp(8), 0, dp(6))
        }
        body.addView(returnDest)
        returnList = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        body.addView(returnList)
        body.addView(labelView("정류장·역 이름과 거리는 지도 데이터 기준입니다. 실시간 도착·막차는 아래 길찾기에서 확인하세요.").apply {
            setTextColor(color(R.color.muted))
            textSize = 9.5f
            setPadding(0, dp(6), 0, dp(8))
        })
        val acts = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        acts.addView(quickChip("네이버 대중교통") { openNaver() })
        acts.addView(quickChip("카카오맵") { openKakao() })
        acts.addView(quickChip("영업 거점으로") { saveSelectedAsWork() })
        acts.addView(quickChip("새로고침") { renderReturn() })
        body.addView(acts)
        card.addView(body)
        host.addView(card)

        refreshAll(force = true)
    }

    /** 알림에서 열렸을 때 — 카드를 펼치고 최신 위치로 다시 그린다. */
    fun openReturnCard() {
        if (returnBody == null) setupReturnCard()
        if (!returnExpanded) toggleReturnCard()
        renderReturn()
    }

    private fun toggleReturnCard() {
        returnExpanded = !returnExpanded
        returnBody?.visibility = if (returnExpanded) View.VISIBLE else View.GONE
        returnArrow?.text = if (returnExpanded) "▴" else "▾"
        if (returnExpanded) renderReturn()
    }

    /** 위치는 최신 GPS → 마지막 콜을 마친 자리 순. 둘 다 없으면 위치 안내. */
    private fun returnPosition(): Pair<Double, Double>? {
        ZoneLocator.lastLocation(ctx)?.let { (lat, lng) ->
            if (lat != 0.0 || lng != 0.0) return lat to lng
        }
        val la = Prefs.lastRideEndLat(ctx)
        val ln = Prefs.lastRideEndLng(ctx)
        if (la != null && ln != null) return la to ln
        return null
    }

    fun renderReturn() {
        val sum = returnSummary ?: return
        val pos = returnPosition()
        if (pos == null) {
            sum.text = "위치 확인 중…"
            returnDest?.text = "운행을 마치면 그 자리 기준으로 복귀 안내가 채워집니다."
            returnList?.removeAllViews()
            returnRegionChips?.removeAllViews()
            returnSpotChips?.removeAllViews()
            returnResult = null
            return
        }
        val work = Prefs.workSpot(ctx)
        val home = Prefs.homeSpot(ctx)
        val r = ReturnGuide.compute(pos.first, pos.second, work, home, returnPickKey)
        returnResult = r
        if (r == null) {
            sum.text = "위치 없음"
            return
        }
        sum.text = r.headline()

        /* ① 권역 칩 — 일곱 권역. 지금 고른 거점이 속한 권역이 켜진다. */
        returnRegionChips?.removeAllViews()
        ReturnCatalog.regions.forEach { name ->
            val on = name == r.selectedRegion
            returnRegionChips?.addView(chip(name, on) {
                val picked = r.selectRegion(name)
                returnPickKey = picked.selected.spot.key
                renderReturn()
            })
        }

        /* ② 거점 칩 — 그 권역의 거점을 가나다 순으로. 누르면 그 거점 기준으로 바로 바뀜. */
        val workKey = ReturnCatalog.migrateKey(work)
        val homeKey = ReturnCatalog.migrateKey(home)
        val grouped = r.spotsOf(r.selectedRegion)
        returnRegionLabel?.text = r.selectedRegion + " 거점 " + grouped.size + "곳 — 가나다 순"
        returnSpotChips?.removeAllViews()
        grouped.forEach { sd ->
            val mark = when (sd.spot.key) {
                workKey -> " ⭐"
                homeKey -> " 🏠"
                else -> ""
            }
            val on = sd.spot.key == r.selected.spot.key
            returnSpotChips?.addView(chip(sd.spot.name + mark, on) {
                returnPickKey = sd.spot.key
                renderReturn()
            })
        }

        val nearestHere = grouped.minByOrNull { it.distM }
        returnDest?.text = buildString {
            append(r.selectedRegion).append(" · ").append(r.selected.spot.name)
            append("  ").append(ReturnGuide.fmtM(r.selected.distM))
                .append(" (도보 ").append(r.selected.walkMin).append("분)")
            if (nearestHere != null && nearestHere.spot.key == r.selected.spot.key) {
                append(" · 지금 자리에서 가장 가까운 거점")
            }
        }

        returnList?.removeAllViews()
        r.stations.forEach { s ->
            returnList?.addView(returnRow("🚇", s.name, s.distM, s.walkMin))
        }
        r.stops.forEach { s ->
            returnList?.addView(returnRow("🚏", s.name, s.distM, s.walkMin))
        }
        if ((r.stations.isEmpty()) && (r.stops.isEmpty())) {
            returnList?.addView(labelView("이 거점 2km 안에 등록된 정류장·역이 없습니다. 아래 지도 길찾기로 확인해 주세요.").apply {
                setTextColor(color(R.color.muted))
                textSize = 10.5f
            })
        }
        val here = r.hereStation ?: r.hereStop
        if (here != null) {
            returnList?.addView(labelView(
                "지금 자리 주변 · " + (if (r.hereStation != null) "🚇 " else "🚏 ") + here.name +
                    " " + ReturnGuide.fmtM(here.distM)
            ).apply {
                setTextColor(color(R.color.muted))
                textSize = 10f
                setPadding(0, dp(6), 0, 0)
            })
        }
    }

    private fun sectionLabel(text: String): TextView = labelView(text).apply {
        setTextColor(color(R.color.muted))
        textSize = 9.5f
        setPadding(0, dp(6), 0, dp(3))
    }

    private fun chip(label: String, on: Boolean, onClick: () -> Unit): TextView =
        TextView(ctx).apply {
            text = label
            textSize = 10f
            setTextColor(color(if (on) R.color.accent else R.color.muted))
            setPadding(dp(9), dp(4), dp(9), dp(4))
            background = activity.getDrawable(if (on) R.drawable.bg_chip_on else R.drawable.bg_chip_off)
            isClickable = true
            setOnClickListener { onClick() }
            val p = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            p.marginEnd = dp(5)
            layoutParams = p
        }

    private fun returnRow(icon: String, name: String, distM: Int, walkMin: Int): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, dp(3))
            addView(labelView("$icon $name").apply {
                textSize = 11.5f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(labelView("도보 ${walkMin}분").apply {
                textSize = 9.5f
                setTextColor(color(R.color.muted))
                setPadding(dp(6), 0, dp(6), 0)
            })
            addView(labelView(ReturnGuide.fmtM(distM)).apply {
                textSize = 11f
                setTextColor(color(R.color.accent))
                setTypeface(null, Typeface.BOLD)
            })
        }

    private fun openNaver() {
        val r = returnResult ?: return
        ReturnGuide.openMaps(
            ctx,
            android.content.Intent(android.content.Intent.ACTION_VIEW, ReturnGuide.naverAppUri(r, r.selected.spot)),
            ReturnGuide.naverUri(r, r.selected.spot)
        )
    }

    private fun openKakao() {
        val r = returnResult ?: return
        ReturnGuide.openMaps(
            ctx,
            android.content.Intent(android.content.Intent.ACTION_VIEW, ReturnGuide.kakaoAppUri(r, r.selected.spot)),
            ReturnGuide.kakaoUri(r.selected.spot)
        )
    }

    /** 지금 보고 있는 거점을 영업 거점 또는 퇴근 지역으로 저장한다. */
    private fun saveSelectedAsWork() {
        val spot = returnResult?.selected?.spot ?: return
        AlertDialog.Builder(activity)
            .setTitle(spot.name)
            .setItems(arrayOf("영업 거점으로", "퇴근 지역으로")) { _, pick ->
                if (pick == 0) {
                    Prefs.setWorkSpot(ctx, spot.key)
                    toast(spot.name + "을(를) 영업 거점으로 저장했습니다")
                } else {
                    Prefs.setHomeSpot(ctx, spot.key)
                    toast(spot.name + "을(를) 퇴근 지역으로 저장했습니다")
                }
                renderReturn()
            }
            .show()
    }

}
