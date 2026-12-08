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
import com.aicallradar.app.data.DrivingLogRepository
import com.aicallradar.app.data.Prefs
import com.aicallradar.app.data.RideEntry
import com.aicallradar.app.data.RidePayment
import com.aicallradar.app.data.RideRules
import com.aicallradar.app.data.RideTotals
import com.aicallradar.app.data.ShiftClock
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 운행일지(가계부) 화면 — 낮 12시 기준 하루 정산, 월별 달력, 앱별 비교, 3초 수정.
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
        val todays = all.filter { it.shiftDate == today }

        renderSummary(todays)
        renderApps(todays)
        renderCalendar(all)
        renderList(all)
    }

    private fun bind() {
        tvShift = activity.findViewById(R.id.tvLogShift)
        tvNet = activity.findViewById(R.id.tvLogNet)
        tvCount = activity.findViewById(R.id.tvLogCount)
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

    private fun renderSummary(todays: List<RideEntry>) {
        val t = RideTotals.of(todays)
        val today = ShiftClock.shiftDate(System.currentTimeMillis())
        tvShift.text = ShiftClock.label(today) + " 기준 오늘"
        tvNet.text = won(t.net)
        tvCount.text = t.count.toString() + "건"
        tvFare.text = "총 요금 " + won(t.fare)
        tvFees.text = "수수료 " + won(t.commission) + " · 보험료 " + won(t.insurance)
        tvTransit.text = "교통비 " + won(t.transit) + " · 팁·경유 +" + won(t.tip + t.stopover)
        tvHint.text = if (t.count == 0) {
            "기사 앱에서 콜을 수락하면 배정 완료 화면을 읽어 자동으로 한 줄 남깁니다."
        } else {
            "콜 " + t.count + "건 평균 순수익 " + won(if (t.count == 0) 0 else t.net / t.count) +
                (if (t.excludedCount > 0) " · 제외 " + t.excludedCount + "건" else "")
        }
    }

    private fun renderApps(todays: List<RideEntry>) {
        appCompare.removeAllViews()
        val totals: List<AppTotal> = AppTotal.of(todays)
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
            setPadding(0, 0, dp(6), 0)
        }
        top.addView(app)
        val time = TextView(ctx).apply {
            text = timeFmt.format(Date(entry.acceptedAt)) + " · " + entry.paymentLabel() +
                " · " + entry.commissionPct + "%"
            textSize = 10f
            setTextColor(color(R.color.muted))
        }
        top.addView(time, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val net = TextView(ctx).apply {
            text = if (entry.excluded) "제외" else won(entry.net)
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

        val metaText = StringBuilder("요금 " + won(entry.fare))
        if (entry.tip > 0) metaText.append(" · 팁 +" + won(entry.tip))
        if (entry.stopover > 0) metaText.append(" · 경유 +" + won(entry.stopover))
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
        toast("저장했습니다 · 순수익 " + won(entry.net))
    }

    private fun confirmDelete(entry: RideEntry) {
        AlertDialog.Builder(ctx)
            .setTitle("운행 삭제")
            .setMessage(entry.routeLabel() + " · " + won(entry.fare) + "\n이 기록을 지울까요?")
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
        var app = CallApp.KAKAO.id
        var payment = RidePayment.PREPAID

        val appRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        box.addView(labelView("콜 앱"))
        val appChips = ArrayList<TextView>()
        for (a in CallApp.values()) {
            val chip = dialogChip(a.label, a.id == app) { id ->
                app = id
                for (c in appChips) c.setTextColor(color(R.color.muted))
                appChips.firstOrNull { it.text == CallApp.fromId(id).label }
                    ?.setTextColor(color(R.color.accent))
            }
            appChips.add(chip)
            appRow.addView(chip)
        }
        box.addView(appRow)

        val payRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        box.addView(labelView("결제"))
        val payChips = ArrayList<TextView>()
        for (p in listOf(RidePayment.PREPAID, RidePayment.CASH)) {
            val chip = dialogChip(RidePayment.label(p), p == payment) { _ ->
                payment = p
                for (c in payChips) c.setTextColor(color(R.color.muted))
                payChips.firstOrNull { it.text == RidePayment.label(p) }?.setTextColor(color(R.color.accent))
            }
            payChips.add(chip)
            payRow.addView(chip)
        }
        box.addView(payRow)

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
                    auto = false
                )
                DrivingLogRepository.appendIfNew(ctx, entry)
                refreshAll(force = true)
                toast("운행 1건을 넣었습니다 · 순수익 " + won(entry.net))
                dialog.dismiss()
            }
        }
        dialog.show()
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

    private fun dialogChip(label: String, selected: Boolean, onPick: (String) -> Unit): TextView =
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
            val id = when (label) {
                CallApp.KAKAO.label -> CallApp.KAKAO.id
                CallApp.TMAP.label -> CallApp.TMAP.id
                CallApp.COLMA.label -> CallApp.COLMA.id
                CallApp.LOGI.label -> CallApp.LOGI.id
                "현금" -> RidePayment.CASH
                else -> RidePayment.PREPAID
            }
            setOnClickListener { onPick(id) }
        }

    // --------------------------------------------------------------- helpers

    private fun won(value: Int): String = wonFmt.format(value) + "원"

    private fun shortWon(value: Int): String = when {
        value == 0 -> "0"
        value >= 10000 -> (value / 10000) .toString() + "만"
        value <= -10000 -> (value / 10000).toString() + "만"
        else -> (value / 1000).toString() + "천"
    }

    private fun color(res: Int): Int = activity.getColor(res)

    private fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density).toInt()

    private fun toast(message: String) {
        Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
    }
}
