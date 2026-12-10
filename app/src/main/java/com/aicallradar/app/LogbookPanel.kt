package com.aicallradar.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.aicallradar.app.data.AppTotal
import com.aicallradar.app.data.CallApp
import com.aicallradar.app.data.CallType
import com.aicallradar.app.data.DrivingLogRepository
import com.aicallradar.app.data.Money
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.RideEntry
import com.aicallradar.app.data.RidePayment
import com.aicallradar.app.data.RideRules
import com.aicallradar.app.data.ReturnCatalog
import com.aicallradar.app.data.ReturnGuide
import com.aicallradar.app.data.RideTotals
import com.aicallradar.app.data.ShiftClock
import com.aicallradar.app.data.ShiftCompare
import com.aicallradar.app.data.ShiftStats
import com.aicallradar.app.data.ZoneLocator
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 운행일지(가계부) 화면 — 오전 08:00 기준 하루 정산(카카오와 동일), 월별 달력, 앱별 비교, 3초 수정.
 *
 * 모든 값은 기기 안의 [DrivingLogRepository] 에서만 온다. 화면은 [refreshAll] 로 다시 그린다.
 */
class LogbookPanel(private val activity: Activity) {

    private val wonFmt = NumberFormat.getNumberInstance(Locale.KOREA)
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.KOREA)
    private val dayFmt = SimpleDateFormat("MM/dd", Locale.KOREA)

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
    private lateinit var logList: LinearLayout
    private lateinit var tvLogEmpty: TextView
    private lateinit var btnAddRide: TextView
    private lateinit var etInsurance: EditText
    private lateinit var btnSaveInsurance: TextView
    private lateinit var swLogAuto: Switch
    private lateinit var tvRules: TextView

    private var monthKey: String = ShiftClock.monthKey(ShiftClock.shiftDate(System.currentTimeMillis()))
    private var filterDate: String? = null
    private var lastVersion = Long.MIN_VALUE

    private val ctx: Context get() = activity

    // ------------------------------------------------------------------ setup

    fun setup() {
        bind()
        buildWeekdayHeader()
        wire()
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
        renderSummary(all)
        renderApps(all.filter { it.shiftDate == ShiftClock.shiftDate(System.currentTimeMillis()) })
        renderCalendar(all)
        renderList(all)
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
        logList = activity.findViewById(R.id.logList)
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
        btnClearFilter.setOnClickListener { filterDate = null; refreshAll(force = true) }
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

    private fun renderSummary(all: List<RideEntry>) {
        val today = ShiftClock.shiftDate(System.currentTimeMillis())
        val todays = all.filter { it.shiftDate == today }
        val t = RideTotals.of(todays)
        val s = ShiftStats.of(todays)

        tvShift.text = ShiftClock.label(today) + " 기준 오늘"
        tvNet.text = won(t.net)
        tvCount.text = t.count.toString() + "건"
        tvTime.text = "콜 " + t.count + "건 · 근무 " + hm(s.workMin) + " · 시간당 " + won(s.perHour)
        tvWait.text = "총 대기 " + s.waitMin + "분 · 운행 " + s.rideMin + "분"
        tvDist.text = "운행 " + km(s.rideKm) + " · 배정후이동 " + km(s.pickupKm) + " · 자리이동 " + km(s.idleKm)
        tvFare.text = "총 요금 " + won(t.fare)
        tvFees.text = "수수료 " + won(t.commission) + " · 보험료 " + won(t.insurance)
        tvTransit.text = "교통비 " + won(t.transit) + " · 팁·경유 +" + won(t.tip + t.stopover)
        tvHint.text = if (t.count == 0) {
            "기사 앱에서 콜을 수락하면 배정 완료 화면을 읽어 자동으로 쏙니다. 콜을 잡은 시각 · 운행 시작 · 운행 완료까지 저절로 기록됩니다."
        } else {
            "콜 " + t.count + "건 평균 순수익 " + won(if (t.count == 0) 0 else t.net / t.count) +
                (if (t.excludedCount > 0) " · 제외 " + t.excludedCount + "건" else "")
        }
        renderVs(all, today, t.net)
    }

    /** 어제(직전 근무일) '같은 시각까지'와 견준다. */
    private fun renderVs(all: List<RideEntry>, today: String, todayNet: Int) {
        val prevKey = ShiftClock.addDays(today, -1)
        val prev = all.filter { it.shiftDate == prevKey }
        if (prev.isEmpty()) {
            tvVs.text = "어제 같은 시각 기록 없음 — 하루 지나면 비교가 나옵니다"
            tvVs.setTextColor(color(R.color.muted))
            return
        }
        val now = System.currentTimeMillis()
        val elapsedMin = ((now - ShiftClock.shiftStartMs(today)) / 60_000L).toInt().coerceAtLeast(0)
        val prevNet = ShiftCompare.netUntil(prev, prevKey, elapsedMin)
        val diff = todayNet - prevNet
        if (prevNet == 0 && todayNet == 0) {
            tvVs.text = "어제 같은 시각과 달리 아직 기록이 없습니다"
            tvVs.setTextColor(color(R.color.muted))
            return
        }
        val arrow = if (diff >= 0) "▲" else "▼"
        tvVs.text = "어제 같은 시각 대비 " + (if (diff >= 0) "+" else "-") +
            wonFmt.format(Math.abs(diff)) + "원 " + arrow + " · 어제 " + won(prevNet)
        tvVs.setTextColor(color(if (diff >= 0) R.color.good else R.color.hot))
    }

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
            row.addView(dayCell(dateKey, day, byDay[dateKey] ?: emptyList(), dateKey == todayKey), cellParams())
            day++
            column++
        }
        while (column in 1..6) {
            row.addView(emptyCell(), cellParams())
            column++
        }
        if (row.childCount > 0) calendar.addView(row)

        tvCalLegend.text = "칸의 작은 글씨는 '콜수·순수익'입니다. 날짜를 누르면 그날 운행만 아래에 보입니다."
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

    private fun dayCell(dateKey: String, day: Int, entries: List<RideEntry>, isToday: Boolean): LinearLayout {
        val totals = RideTotals.of(entries)
        val selected = filterDate == dateKey
        val cell = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(1), dp(3), dp(1), dp(3))
            minimumHeight = dp(40)
            background = activity.getDrawable(if (selected) R.drawable.bg_chip_on else R.drawable.bg_chip_off)
            isClickable = true
            setOnClickListener {
                filterDate = if (filterDate == dateKey) null else dateKey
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

    // ------------------------------------------------------------------ list

    private fun renderList(all: List<RideEntry>) {
        logList.removeAllViews()
        val filtered = if (filterDate != null) all.filter { it.shiftDate == filterDate } else all.take(60)

        tvLogFilter.text = if (filterDate == null) {
            "전체 기간 · 최근 " + filtered.size + "건"
        } else {
            val t = RideTotals.of(all.filter { it.shiftDate == filterDate })
            filterDate + " · " + t.count + "건 · 순수익 " + won(t.net)
        }

        tvLogEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE

        var lastShift = ""
        for (entry in filtered) {
            if (filterDate == null && entry.shiftDate != lastShift) {
                lastShift = entry.shiftDate
                val t = RideTotals.of(all.filter { it.shiftDate == entry.shiftDate })
                logList.addView(shiftHeader(entry.shiftDate, t))
            }
            logList.addView(rideRow(entry))
        }
    }

    private fun shiftHeader(shiftDate: String, totals: RideTotals): TextView =
        TextView(ctx).apply {
            text = ShiftClock.label(shiftDate) + " · " + totals.count + "건 · " + won(totals.net)
            textSize = 11f
            setTextColor(color(R.color.accent))
            setPadding(0, dp(10), 0, dp(4))
            typeface = Typeface.DEFAULT_BOLD
        }

    private fun rideRow(entry: RideEntry): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = activity.getDrawable(R.drawable.bg_chip_off)
            setPadding(dp(10), dp(8), dp(10), dp(6))
            val p = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            p.topMargin = dp(6)
            layoutParams = p
            isClickable = true
            setOnClickListener { openEditDialog(entry) }
        }

        val top = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val app = TextView(ctx).apply {
            text = entry.appLabel()
            textSize = 10f
            setTextColor(color(R.color.accent))
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, dp(5), 0)
        }
        top.addView(app)
        if (entry.grade.isNotBlank()) {
            val chip = TextView(ctx).apply {
                text = entry.gradeLabel()
                textSize = 9.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(color(gradeColor(entry.grade)))
                setPadding(dp(5), dp(1), dp(5), dp(1))
                background = activity.getDrawable(R.drawable.bg_card)
            }
            val p = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            p.marginEnd = dp(5)
            top.addView(chip, p)
        }
        val time = TextView(ctx).apply {
            text = timeFmt.format(Date(entry.acceptedAt)) + " · " + entry.paymentLabel() +
                " · " + entry.commissionPct + "%"
            textSize = 10f
            setTextColor(color(R.color.muted))
        }
        top.addView(time, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val net = TextView(ctx).apply {
            text = if (entry.excluded) "제외" else rideMoney(entry, entry.net)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(color(if (entry.excluded) R.color.muted else R.color.good))
        }
        top.addView(net)
        row.addView(top)

        val route = TextView(ctx).apply {
            text = entry.routeLabel()
            textSize = 12f
            setTextColor(color(if (entry.excluded) R.color.muted else R.color.text))
            maxLines = 2
            setPadding(0, dp(2), 0, 0)
        }
        row.addView(route)

        // 배정 시각 · 배정후이동 · 운행 · 총소요 · 거리 — 앱이 자동으로 잡아 둔 시간/거리.
        val timing = ArrayList<String>()
        timing.add(timeFmt.format(Date(entry.acceptedAt)) + " 배정")
        entry.waitMin?.let { if (it > 0) timing.add("⏱ " + it + "분 대기") }
        entry.moveMin?.let { timing.add("이동 " + it + "분") }
        entry.rideMin?.let { timing.add("운행 " + it + "분") }
        entry.totalMin?.let { timing.add("총 " + it + "분") }
        val kmText = ArrayList<String>()
        entry.pickupDistM?.let { kmText.add(it.toString() + "m") }
        entry.rideDistKm?.let { kmText.add(String.format(Locale.KOREA, "%.1f", it) + "km") }
        val timingView = TextView(ctx).apply {
            text = timing.joinToString(" · ") + (if (kmText.isEmpty()) "" else " · " + kmText.joinToString(" / "))
            textSize = 10f
            setTextColor(color(R.color.muted))
            setPadding(0, dp(3), 0, 0)
        }
        row.addView(timingView)

        val metaText = StringBuilder("요금 " + rideMoney(entry, entry.fare))
        if (entry.tip > 0) metaText.append(" · 팁 +" + rideMoney(entry, entry.tip))
        if (entry.stopover > 0) metaText.append(" · 경유 +" + rideMoney(entry, entry.stopover))
        if (entry.transit > 0) {
            metaText.append(" · " + (entry.transitKind.ifBlank { "교통" }) + " -" + won(entry.transit))
        }
        if (entry.memo.isNotBlank()) metaText.append(" · " + entry.memo)
        val meta = TextView(ctx).apply {
            text = metaText.toString()
            textSize = 10f
            setTextColor(color(R.color.muted))
        }
        row.addView(meta)

        if (!entry.excluded) {
            val quick = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(5), 0, 0)
            }
            quick.addView(quickChip("팁 +") { askAmount("팁", entry.tip) { v -> save(entry.copy(tip = v)) } })
            quick.addView(quickChip("경유 +") { askAmount("경유비", entry.stopover) { v -> save(entry.copy(stopover = v)) } })
            quick.addView(quickChip("교통 +") { askAmount("교통비(" + entry.transitKind.ifBlank { "셔틀/택시/버스" } + ")", entry.transit) { v -> save(entry.copy(transit = v)) } })
            quick.addView(quickChip("수정") { openEditDialog(entry) })
            row.addView(quick)
        } else {
            val quick = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            quick.addView(quickChip("되살리기") { save(entry.copy(excluded = false)) })
            quick.addView(quickChip("삭제") { confirmDelete(entry) })
            row.addView(quick)
        }
        return row
    }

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

    // --------------------------------------------------------------- helpers

    private fun won(value: Int): String = wonFmt.format(value) + "원"

    /** 운행 한 건의 금액 — 그 콜을 받은 앱의 단위(카카오T·티맵 P / 콜마너·로지 원). */
    private fun rideMoney(entry: RideEntry, value: Int): String =
        Money.text(entry.app, value, entry.payment == RidePayment.CASH)

    /** 분 → `11시간 42분` */
    private fun hm(minutes: Int): String {
        if (minutes <= 0) return "0분"
        val h = minutes / 60
        val m = minutes % 60
        return if (h > 0) h.toString() + "시간 " + m + "분" else m.toString() + "분"
    }

    /** km → `168.1km` */
    private fun km(value: Double): String = String.format(Locale.KOREA, "%.1f", value) + "km"

    private fun shortWon(value: Int): String = when {
        value == 0 -> "0"
        value >= 10000 -> (value / 10000) .toString() + "만"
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
    // ==================================================== 복귀 교통편 (v1.0.15)

    private var returnHost: LinearLayout? = null
    private var returnBody: LinearLayout? = null
    private var returnSummary: TextView? = null
    private var returnArrow: TextView? = null
    private var returnTabs: LinearLayout? = null
    private var returnDest: TextView? = null
    private var returnList: LinearLayout? = null
    private var returnExpanded = false
    private var returnTabKey: String? = null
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
        returnTabs = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        body.addView(returnTabs)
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
        acts.addView(quickChip("거점 설정") { openSpotPicker() })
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
            returnTabs?.removeAllViews()
            returnResult = null
            return
        }
        val r = ReturnGuide.compute(pos.first, pos.second, Prefs.workSpot(ctx), Prefs.homeSpot(ctx))
        returnResult = r
        if (r == null) {
            sum.text = "위치 없음"
            return
        }
        sum.text = r.headline()

        val targets = r.targets
        if (returnTabKey == null || targets.none { it.kind == returnTabKey }) {
            returnTabKey = targets.firstOrNull()?.kind
        }
        returnTabs?.removeAllViews()
        targets.forEach { t ->
            val on = t.kind == returnTabKey
            returnTabs?.addView(chip(t.label, on) { returnTabKey = t.kind; renderReturn() })
        }

        val cur = targets.firstOrNull { it.kind == returnTabKey }
        returnDest?.text = if (cur == null) {
            "설정에서 영업 거점을 고르면 복귀 목적지가 정해집니다."
        } else {
            buildString {
                append(cur.label).append(" · ").append(cur.spot.name)
                append("  ").append(ReturnGuide.fmtM(cur.distM)).append(" (도보 ").append(cur.walkMin).append("분)")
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
            returnList?.addView(labelView("2km 안에 등록된 정류장·역이 없습니다. 아래 지도 길찾기로 확인해 주세요.").apply {
                setTextColor(color(R.color.muted))
                textSize = 10.5f
            })
        }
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
        val t = r.targets.firstOrNull { it.kind == returnTabKey } ?: return
        ReturnGuide.openMaps(
            ctx,
            android.content.Intent(android.content.Intent.ACTION_VIEW, ReturnGuide.naverAppUri(r, t)),
            ReturnGuide.naverUri(r, t)
        )
    }

    private fun openKakao() {
        val r = returnResult ?: return
        val t = r.targets.firstOrNull { it.kind == returnTabKey } ?: return
        ReturnGuide.openMaps(
            ctx,
            android.content.Intent(android.content.Intent.ACTION_VIEW, ReturnGuide.kakaoAppUri(r, t)),
            ReturnGuide.kakaoUri(t)
        )
    }

    /** 영업 거점·퇴근 지역 고르기 — 스팟 목록에서 한 번에 고른다. */
    private fun openSpotPicker() {
        val spots = ReturnCatalog.spots
        val labels = ArrayList<String>()
        labels.add("자동 (가까운 서울 허브)")
        spots.forEach { labels.add((if (it.hub) "서울 · " else "경기·인천 · ") + it.name) }
        AlertDialog.Builder(activity)
            .setTitle("영업 거점 · 퇴근 지역")
            .setItems(labels.toTypedArray()) { _, which ->
                if (which == 0) {
                    Prefs.setWorkSpot(ctx, null)
                    toast("영업 거점을 자동으로 두었습니다")
                    renderReturn()
                    return@setItems
                }
                val spot = spots[which - 1]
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
            .show()
    }

}
