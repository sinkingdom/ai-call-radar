package com.aicallradar.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.aicallradar.app.data.CallLogStore
import com.aicallradar.app.data.CallRank
import com.aicallradar.app.data.CallRecord
import com.aicallradar.app.data.CallSummary
import com.aicallradar.app.data.CallType
import com.aicallradar.app.data.CallTypeStyle
import com.aicallradar.app.data.CallWindow
import com.aicallradar.app.data.Money
import com.aicallradar.app.data.RideBand
import com.aicallradar.app.data.ShiftClock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 📥 내 수신 콜 — 내 폰이 포착한 콜을 최신순으로 보여 준다.
 *
 * 운행일지([LogbookPanel])는 **배정이 완료된 운행**만 다루고, 여기에는 콜 카드가 떴던 모든 콜이 남는다
 * (기기 안 `calls.jsonl`, 최근 30일 · 최대 6,000건). 시각 · 등급 색 배지 · 출발→도착 · 요금을 한 줄씩 보여 주고,
 * 한 건을 누르면 상세(결제·실수령·배지·스팟)를 띄운다.
 *
 * 맨 위는 제목 · 건수 요약 · 시간 필터(5분/10분/30분/전체, 기본 전체) 세 줄뿐이다. 고른 구간은
 * 목록과 요약 건수에 함께 적용된다.
 */
class CallsPanel(private val activity: Activity) {

    private lateinit var tvSummary: TextView
    private lateinit var filterRow: LinearLayout
    private lateinit var etaFilter: LinearLayout
    private lateinit var list: LinearLayout
    private lateinit var tvEmpty: TextView

    /** 지금 고른 시간 구간 — 기본은 '전체'. */
    private var window: CallWindow = CallWindow.DEFAULT

    /** 지금 고른 운행 시간 구간 — null 이면 전체. */
    private var etaBand: RideBand? = null

    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.KOREA)
    private val dayFmt = SimpleDateFormat("MM/dd", Locale.KOREA)

    private val ctx: Context get() = activity

    /** 마지막으로 그린 기록의 서명 — 같은 데이터면 다시 그리지 않는다. */
    private var lastKey: String = ""

    fun setup() {
        tvSummary = activity.findViewById(R.id.tvCallsSummary)
        filterRow = activity.findViewById(R.id.callsFilter)
        etaFilter = activity.findViewById(R.id.callsEtaFilter)
        list = activity.findViewById(R.id.callsList)
        tvEmpty = activity.findViewById(R.id.tvCallsEmpty)
        buildFilter()
        buildEtaFilter()
        refreshAll(force = true)
    }

    /** 5분 · 10분 · 30분 · 전체 칩 — 고른 것만 켜진 색으로 보인다. */
    private fun buildFilter() {
        filterRow.removeAllViews()
        for (option in CallWindow.values()) {
            val on = option == window
            filterRow.addView(TextView(ctx).apply {
                text = option.label
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(color(if (on) R.color.accent else R.color.muted))
                setPadding(dp(11), dp(5), dp(11), dp(5))
                background = activity.getDrawable(if (on) R.drawable.bg_chip_on else R.drawable.bg_chip_off)
                isClickable = true
                contentDescription = "수신 콜 " + option.label + " 필터"
                setOnClickListener { selectWindow(option) }
                val p = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                p.marginEnd = dp(6)
                layoutParams = p
            })
        }
    }

    /** 필터를 바꾸면 칩 색만 다시 칠하고 목록·요약을 다시 그린다. */
    private fun selectWindow(option: CallWindow) {
        if (option == window) return
        window = option
        buildFilter()
        refreshAll(force = true)
    }

    /** 운행 시간 칩 — 전체 · ⚡삥(10분↓) · 🏃단거리(11~20분) · 🚗중거리(21~39분) · 🛣장거리(40분+). */
    private fun etaOptions(): List<Pair<RideBand?, String>> = listOf(
        null to "전체",
        RideBand.BBANG to "⚡삥 10분↓",
        RideBand.SHORT to "🏃단거리 11~20",
        RideBand.MID to "🚗중거리 21~39",
        RideBand.LONG to "🛣장거리 40+"
    )

    private fun buildEtaFilter() {
        etaFilter.removeAllViews()
        for ((band, label) in etaOptions()) {
            val on = band == etaBand
            etaFilter.addView(TextView(ctx).apply {
                text = label
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(color(if (on) R.color.accent else R.color.muted))
                setPadding(dp(10), dp(5), dp(10), dp(5))
                background = activity.getDrawable(if (on) R.drawable.bg_chip_on else R.drawable.bg_chip_off)
                isClickable = true
                contentDescription = "수신 콜 운행 시간 " + (band?.label ?: "전체") + " 필터"
                setOnClickListener { selectEta(band) }
                val p = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                p.marginEnd = dp(6)
                layoutParams = p
            })
        }
    }

    private fun selectEta(band: RideBand?) {
        if (band == etaBand) return
        etaBand = band
        buildEtaFilter()
        refreshAll(force = true)
    }

    fun refreshAll(force: Boolean = false) {
        if (!::list.isInitialized) return
        val all = CallLogStore.recent(ctx, MAX_ROWS)
        val now = System.currentTimeMillis()
        val key = all.size.toString() + "|" + (all.firstOrNull()?.id ?: "") + "|" +
            (now / 60_000L) + "|" + window.id + "|" + (etaBand?.name ?: "all")
        if (!force && key == lastKey) return
        lastKey = key

        val inWindow = window.within(all, now)
        // 운행 시간 칩 — 전체면 시간 없는 콜도 그대로, 구간을 고르면 그 구간 콜만.
        val shown = if (etaBand == null) inWindow else inWindow.filter { RideBand.ofMinutes(it.etaMin) == etaBand }
        val shift = ShiftClock.shiftDate(now)
        val today = all.count { ShiftClock.shiftDate(it.receivedAt) == shift }
        tvSummary.text = CallSummary.line(all.size, shown.size, window, today)

        list.removeAllViews()
        tvEmpty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        if (shown.isEmpty()) tvEmpty.text = CallSummary.emptyHint(all.size, window)

        var lastDay = ""
        val perDay = shown.groupingBy { dayFmt.format(Date(it.receivedAt)) }.eachCount()
        for (record in shown) {
            val day = dayFmt.format(Date(record.receivedAt))
            if (day != lastDay) {
                lastDay = day
                list.addView(dayHeader(record.receivedAt, perDay[day] ?: 0))
            }
            list.addView(callRow(record))
        }
    }

    // ------------------------------------------------------------------ rows

    private fun dayHeader(at: Long, count: Int): TextView {
        val now = System.currentTimeMillis()
        val label = when (dayFmt.format(Date(at))) {
            dayFmt.format(Date(now)) -> "오늘"
            dayFmt.format(Date(now - 24L * 60L * 60L * 1000L)) -> "어제"
            else -> dayFmt.format(Date(at))
        }
        return TextView(ctx).apply {
            text = label + " · " + count + "건"
            textSize = 11f
            setTextColor(color(R.color.accent))
            setPadding(0, dp(10), 0, dp(4))
            typeface = Typeface.DEFAULT_BOLD
        }
    }

    private fun callRow(record: CallRecord): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = activity.getDrawable(R.drawable.bg_chip_off)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            isClickable = true
            setOnClickListener { showDetail(record) }
            val p = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            p.topMargin = dp(6)
            layoutParams = p
        }

        val top = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val badge = TextView(ctx).apply {
            text = CallType.fromId(record.type).short
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(CallTypeStyle.colorInt(record.type) ?: color(R.color.muted))
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = pill(CallTypeStyle.colorInt(record.type))
        }
        top.addView(badge)

        val time = TextView(ctx).apply {
            text = timeFmt.format(Date(record.receivedAt)) + " · " + record.appLabel()
            textSize = 10f
            setTextColor(color(R.color.muted))
            setPadding(dp(7), 0, 0, 0)
        }
        top.addView(time, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        // 최근 수신 순서 자리 — 서버가 같은 콜을 받은 기기 수·순서를 주기 전에는 '순서 —'(가짜 숫자 없음).
        val rank = CallRank.of(record)
        top.addView(TextView(ctx).apply {
            text = rank.label()
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(color(if (rank.known) R.color.accent else R.color.muted))
            setPadding(dp(7), dp(3), dp(7), dp(3))
            background = pill(if (rank.known) color(R.color.accent) else null)
            contentDescription = rank.describe()
            val p = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            p.marginEnd = dp(7)
            layoutParams = p
        })

        top.addView(TextView(ctx).apply {
            text = money(record, record.fare)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(color(if (record.fare > 0) R.color.good else R.color.muted))
        })
        row.addView(top)

        row.addView(TextView(ctx).apply {
            text = routeLabel(record)
            textSize = 12.5f
            setTextColor(color(R.color.text))
            maxLines = 2
            setPadding(0, dp(3), 0, 0)
        })

        val eta = record.etaMin
        val etaOf = RideBand.ofMinutes(eta)
        if (eta != null && etaOf != null) {
            row.addView(TextView(ctx).apply {
                text = "⏱ 약 " + eta + "분 운행 · " + etaOf.label
                textSize = 10.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(color(R.color.accent))
                setPadding(0, dp(2), 0, 0)
            })
        }

        val meta = StringBuilder("실수령 " + money(record, record.netFare))
        if (record.isCash) meta.append(" (수수료 20% 반영)")
        if (record.badges.isNotEmpty()) meta.append(" · " + record.badges.joinToString(" · "))
        row.addView(TextView(ctx).apply {
            text = meta.toString()
            textSize = 10f
            setTextColor(color(R.color.muted))
            setPadding(0, dp(1), 0, 0)
        })

        return row
    }

    private fun showDetail(record: CallRecord) {
        val body = StringBuilder()
        body.append("시각  ").append(timeFmt.format(Date(record.receivedAt))).append("\n")
        body.append("콜 종류  ").append(record.typeLabel()).append("\n")
        body.append("콜 앱  ").append(record.appLabel()).append("\n")
        body.append("출발  ").append(record.origin.ifBlank { "-" }).append("\n")
        body.append("도착  ").append(record.destination.ifBlank { "-" }).append("\n")
        body.append("표시 요금  ").append(money(record, record.fare)).append("\n")
        body.append("결제  ").append(if (record.isCash) "현금" else "P(선결제)").append("\n")
        body.append("실수령  ").append(money(record, record.netFare)).append("\n")
        record.etaMin?.let { eta ->
            val b = RideBand.ofMinutes(eta)
            body.append("예상 운행  약 ").append(eta).append("분")
            if (b != null) body.append(" (").append(b.label).append(")")
            body.append("\n")
        }
        if (record.zoneId.isNotBlank() && record.zoneId != "unknown") {
            body.append("스팟  ").append(record.zoneId).append("\n")
        }
        val rank = CallRank.of(record)
        body.append("최근 수신 순서  ").append(rank.describe())
        if (record.badges.isNotEmpty()) {
            body.append("배지  ").append(record.badges.joinToString(" · "))
        }
        AlertDialog.Builder(activity)
            .setTitle("수신 콜 상세")
            .setMessage(body.toString().trim())
            .setPositiveButton("닫기", null)
            .show()
    }

    // --------------------------------------------------------------- helpers

    private fun routeLabel(record: CallRecord): String {
        val from = record.origin.ifBlank { "-" }
        val to = record.destination.ifBlank { "-" }
        return from + " → " + to
    }

    /** 카카오T·티맵은 'P', 콜마너·로지는 '원', 현금 콜은 '원'으로 표기한다. */
    private fun money(record: CallRecord, value: Int): String =
        Money.text(record.app, value, record.isCash)

    private fun pill(tint: Int?): GradientDrawable {
        val c = tint ?: color(R.color.muted)
        return GradientDrawable().apply {
            cornerRadius = dp(7).toFloat()
            setColor((c and 0x00FFFFFF) or 0x1A000000)
            setStroke(dp(1), (c and 0x00FFFFFF) or 0x40000000)
        }
    }

    private fun color(id: Int): Int = activity.getColor(id)

    private fun dp(value: Int): Int =
        (value * activity.resources.displayMetrics.density).toInt()

    companion object {
        /** 기기에 남는 기록(30일 · 6,000건) 중 화면에는 최근 300건까지 보여 준다. */
        private const val MAX_ROWS = 300
    }
}
