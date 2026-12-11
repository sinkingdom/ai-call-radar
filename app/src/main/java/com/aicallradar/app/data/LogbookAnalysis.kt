package com.aicallradar.app.data

import java.text.NumberFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 운행일지 AI 분석 — 웹(v1.0.13~)의 표·AI 분석을 안드로이드 네이티브로 옮긴 계산부.
 *
 * 화면(LogbookPanel)과 분리해 두어 기기 없이 단위 테스트로 규칙을 고정한다.
 * 모든 값은 기기 안의 [RideEntry] 목록에서만 나오고 서버·API 를 쓰지 않는다(토큰·크레딧 0원).
 *
 * - 콜마다: 배지(💎 삥 중 삥 · ⏱ 공백 · 🚗 이동김 …) + 1줄 코칭 + 표 아래 AI 분석 칸의 조언 한 문장
 * - 하루: 시간대(2시간) · 동네 · 앱등급 요약과 다음 근무 전략
 * - 스타일(⚡삥 · 🏃단거리 · 🚗중거리 · 🛣장거리 · 🔀믹스)을 고르면 그 시간대 콜만 모수로 쓴다.
 *   구분은 **오직 운행 시간(분)** — 요금·거리는 쓰지 않는다(10분 콜이 3만원이어도 삥).
 */

/** 운행 스타일 — 고른 시간대 콜만 모아 분석한다. */
enum class RunStyle(
    val id: String,
    val emoji: String,
    val shortName: String,
    val full: String,
    val desc: String,
    val cut: String
) {
    BBANG(
        "bbang", "⚡", "삥", "삥", "10분↓",
        "삥 기준 — 운행 10분 이하 콜만 모아 분석합니다. 요금·거리와 상관없이 10분 이하면 삥입니다(3만원 콜이어도 삥). 같은 동네 회전이 나온 곳을 먼저 봅니다."
    ),
    SHORT(
        "short", "🏃", "단거리", "단거리", "11~20분",
        "단거리 기준 — 운행 11~20분 콜만 모아 분석합니다."
    ),
    MID(
        "mid", "🚗", "중거리", "중거리", "21~39분",
        "중거리 기준 — 운행 21~39분 콜만 모아 분석합니다."
    ),
    LONG(
        "long", "🛣️", "장거리", "장거리", "40분+",
        "장거리 기준 — 운행 40분 이상 콜만 모아 분석합니다."
    ),
    MIX(
        "mix", "🔀", "믹스", "믹스", "전체",
        "믹스 기준 — 시간 구분 없이 전체 콜로 시간당 순수익을 봅니다."
    );

    /** 이 스타일이 모으는 거리 구분. 믹스는 전체라 null. */
    val band: RideBand?
        get() = when (this) {
            BBANG -> RideBand.BBANG
            SHORT -> RideBand.SHORT
            MID -> RideBand.MID
            LONG -> RideBand.LONG
            MIX -> null
        }

    companion object {
        fun fromId(id: String?): RunStyle = values().firstOrNull { it.id == id } ?: MIX
    }
}

/** 콜 한 건의 거리 구분 — 삥 · 단거리 · 중거리 · 장거리(운행 시간만으로). */
enum class RideBand(val label: String) {
    BBANG("삥"),
    SHORT("단거리"),
    MID("중거리"),
    LONG("장거리");

    companion object {
        /** 운행 시간(분)만으로 구간을 정한다 — 10분 이하 삥 · 21~39분 중거리 · 40분 이상 장거리. */
        fun ofMinutes(minutes: Int?): RideBand? {
            if (minutes == null || minutes <= 0) return null
            return when {
                minutes <= 10 -> BBANG
                minutes <= 20 -> SHORT
                minutes < 40 -> MID
                else -> LONG
            }
        }
    }
}

/** 표 아래 AI 분석 칸 왼쪽의 상태 배지. kind 는 색을 고르는 키. */
data class AiBadge(val kind: String, val label: String) {
    companion object {
        const val QUICK = "quick"
        const val WAIT = "wait"
        const val MOVE = "move"
        const val GOOD = "good"
        const val PLAIN = "plain"
        const val OUT = "out"
    }
}

/** 콜 한 건의 분석 — 배지 · 펼쳤을 때 코칭 한 줄 · 표 아래 AI 분석 칸의 조언 한 문장. */
data class RideAdvice(
    val badge: AiBadge?,
    val coach: String,
    val advice: String
)

/** 2시간 시간대 묶음. */
data class BandStat(
    val hour: Int,
    val label: String,
    val count: Int,
    val net: Int,
    val wait: Int,
    val perHour: Int
)

/** 동네별 — 건수 · 같은 동네 회전 · 평균 대기. */
data class DongStat(
    val dong: String,
    val count: Int,
    val sameCount: Int,
    val avgWait: Int,
    val sameWait: Int,
    val sameRun: Int,
    val maxWait: Int,
    val avgNet: Int
)

/** 앱·등급별 진짜 효율(분당). */
data class GradeStat(
    val app: String,
    val grade: String,
    val count: Int,
    val net: Int,
    val min: Int,
    val move: Int,
    val total: Int,
    val pickupKm: Double,
    val wait: Int,
    val avgNet: Int,
    val perMin: Double?,
    val moveRatio: Double?,
    val avgWait: Int
) {
    fun gradeLabel(): String = CallType.fromId(grade).labelFor(app)
    fun appLabel(): String = CallApp.fromId(app).label
}

/** 한 근무일 분석 결과. */
data class DayAnalysis(
    val style: RunStyle = RunStyle.MIX,
    val dayCount: Int = 0,
    val styleCount: Int = 0,
    val quickCount: Int = 0,
    val empty: Boolean = false,
    val stats: ShiftStats = ShiftStats.EMPTY,
    val avgRun: Int = 0,
    val avgNet: Int = 0,
    val avgGap: Int? = null,
    val medPerMin: Int = 0,
    val bands: List<BandStat> = emptyList(),
    val dongs: List<DongStat> = emptyList(),
    val grades: List<GradeStat> = emptyList(),
    val rows: List<RideAdvice> = emptyList(),
    val strategy: List<String> = emptyList(),
    val warn: String = ""
)

object LogbookAnalysis {

    /** 동네 이름 — '청담동'·'역삼1동'·'성수동2가'·'화성시 동탄읍' 같은 토막. */
    private val DONG = Regex("([가-힣]{2,6}(?:동|가|읍|면))")

    private val wonFmt: NumberFormat get() = NumberFormat.getNumberInstance(Locale.KOREA)

    // -------------------------------------------------------------- 기본 규칙

    /**
     * 콜마다의 대기(분). 저장된 값이 없으면 **직전 콜이 끝난 때 → 이 콜 배정**으로 메운다.
     * 첫 콜은 앞 콜이 없으므로 null(—). 0~600분 밖(밤새 공백·시각 오류)은 버린다.
     */
    fun waitsOf(entries: List<RideEntry>): List<Int?> {
        val rides = entries.sortedBy { it.acceptedAt }
        val out = ArrayList<Int?>(rides.size)
        rides.forEachIndexed { i, e ->
            val explicit = e.waitMin
            if (explicit != null) {
                out.add(explicit.coerceAtLeast(0))
            } else if (i == 0) {
                out.add(null)
            } else {
                val gap = ((e.acceptedAt - rides[i - 1].endAt) / 60_000L).toInt()
                out.add(if (gap in 0..600) gap else null)
            }
        }
        return out
    }

    /** 운행 시간(분) — 운행 시작→완료가 없으면 배정→완료로 대신한다. */
    private fun runOrTotal(e: RideEntry): Int? {
        val run = e.rideMin
        if (run != null && run > 0) return run
        val tot = e.totalMin
        return if (tot != null) tot else null
    }

    /**
     * 거리 구분 — **오직 운행 시간(분)으로만** 나눈다:
     * 10분 이하 삥 · 11~20분 단거리 · 21~39분 중거리 · 40분 이상 장거리.
     * 요금·거리는 쓰지 않는다(10분 콜이 3만원이어도 삥). 운행 시작~완료(없으면 배정~완료) 시각이
     * 아직 없어 시간을 모르는 콜은 null — 요금·거리로 짐작하지 않고 분류에서 뺀다.
     */
    fun bandOf(e: RideEntry): RideBand? {
        val t = runOrTotal(e)?.takeIf { it > 0 } ?: return null
        return RideBand.ofMinutes(t)
    }

    /** 출발·도착이 같은 동네인가 — 청담동→청담동 같은 회전 콜. */
    fun sameDongOf(e: RideEntry): String {
        val a = dongOf(e.origin)
        val b = dongOf(e.destination)
        return if (a.isNotBlank() && b.isNotBlank() && a == b) a else ""
    }

    /** 삥 중의 삥 — 같은 동네 회전, 또는 운행 5분 이내 초단거리. (삥은 모두 10분 이하라 5분이 그 안의 최단) */
    fun isQuickBbang(e: RideEntry): Boolean {
        if (sameDongOf(e).isNotBlank()) return true
        val t = runOrTotal(e)
        return t != null && t in 1..5
    }

    fun dongOf(text: String?): String {
        val m = DONG.find(text ?: "") ?: return ""
        return m.groupValues[1]
    }

    /** 받침 유무에 따라 '로 / 으로' — '성수동로' 같은 어색한 조사를 막는다. */
    fun josaRo(name: String?): String {
        val s = name ?: ""
        if (s.isEmpty()) return "로"
        val c = s.last().code - 0xAC00
        if (c < 0 || c > 11171) return "로"
        return if (c % 28 == 0) "로" else "으로"
    }

    // ------------------------------------------------------------------ 분석

    /**
     * 하루치 운행을 고른 스타일 기준으로 계산한다.
     *
     * @param entries 그 근무일의 운행(정렬 안 되어 있어도 된다)
     * @param style 고른 운행 스타일
     * @param nowMs 아직 안 끝난 콜의 근무시간을 재는 기준 시각
     */
    fun analyze(
        entries: List<RideEntry>,
        style: RunStyle = RunStyle.MIX,
        nowMs: Long = System.currentTimeMillis()
    ): DayAnalysis {
        val rides = entries.sortedBy { it.acceptedAt }
        val waits = waitsOf(rides)
        val waitOf = HashMap<String, Int?>()
        rides.forEachIndexed { i, e -> waitOf[e.id] = waits[i] }

        val inc = rides.filter { !it.excluded }
        if (inc.isEmpty()) return DayAnalysis(style = style, dayCount = 0, stats = ShiftStats.EMPTY, rows = rides.map { excludedRow() })

        val band = style.band
        val pop = if (band == null) inc else inc.filter { bandOf(it) == band }
        val stats = ShiftStats.of(pop, nowMs)

        val perMin = { e: RideEntry ->
            val use = runOrTotal(e) ?: 0
            if (use > 0) e.net.toDouble() / use else null
        }
        val pms = pop.mapNotNull(perMin).filter { it > 0 }
        val medPerMin = median(pms).roundToInt()
        val runs = pop.mapNotNull { e -> e.rideMin?.takeIf { it > 0 } }
        val avgRun = if (runs.isEmpty()) 0 else runs.average().roundToInt()
        val avgNet = if (pop.isEmpty()) 0 else pop.map { it.net }.average().roundToInt()
        val gaps = pop.mapNotNull { waitOf[it.id] }
        val avgGap = if (gaps.isEmpty()) null else gaps.average().roundToInt()
        val popPickupM = if (pop.isEmpty()) 0 else pop.map { it.pickupDistM ?: 0 }.average().roundToInt()

        val bands = bandsOf(pop, waitOf)
        val dongs = dongsOf(pop, waitOf, style)
        val grades = gradesOf(pop, waitOf)

        // ---- 콜마다 배지·코칭·조언 ----------------------------------------
        val rows = rides.mapIndexed { i, e ->
            if (e.excluded) excludedRow()
            else adviceFor(e, i, style, waitOf[e.id], altDongFor(e, dongs), medPerMin, perMin)
        }

        // ---- 다음 근무 전략 -------------------------------------------------
        val strategy = strategyOf(style, pop, stats, bands, dongs, grades, waitOf, medPerMin, avgNet, avgGap, popPickupM, inc.size)
        val warn = if (pop.size < 5) {
            (if (style == RunStyle.MIX) "표본 ${pop.size}건" else "${style.shortName} 콜 ${pop.size}건") +
                " 누적 중 — 5건이 넘으면 시간대·동네 정밀 분석이 열립니다."
        } else ""

        return DayAnalysis(
            style = style,
            dayCount = inc.size,
            styleCount = pop.size,
            quickCount = if (style == RunStyle.BBANG) pop.count { isQuickBbang(it) } else 0,
            empty = pop.isEmpty(),
            stats = stats,
            avgRun = avgRun,
            avgNet = avgNet,
            avgGap = avgGap,
            medPerMin = medPerMin,
            bands = bands,
            dongs = dongs,
            grades = grades,
            rows = rows,
            strategy = strategy,
            warn = warn
        )
    }

    // ---------------------------------------------------------------- 조각들

    private fun excludedRow() = RideAdvice(
        badge = null,
        coach = "순수익에서 뺀 콜입니다. 눌러서 되살리기로 다시 넣을 수 있습니다.",
        advice = "순수익에서 뺀 콜입니다. 눌러서 되살릴 수 있습니다."
    )

    /**
     * 콜 한 건의 배지·코칭·조언 — 고른 스타일 기준으로 평가하고, 스타일 밖 콜은 왜 뺐는지 알려 준다.
     * 조언(advice)은 표 아래 AI 분석 칸 오른쪽에 그대로 들어가는 **한 문장**이다(숫자 나열 금지).
     */
    private fun adviceFor(
        e: RideEntry,
        index: Int,
        style: RunStyle,
        wv: Int?,
        alt: DongStat?,
        medPerMin: Int,
        perMin: (RideEntry) -> Double?
    ): RideAdvice {
        val mv = e.moveMin ?: 0
        val pickup = e.pickupDistM ?: 0
        val idle = e.idleDistKm ?: 0.0
        val pm = perMin(e)
        val t = runOrTotal(e)
        val net = e.net
        val bnd = bandOf(e)
        val longWait = wv != null && wv >= 20
        val bigIdle = idle >= 2.5
        val longMove = mv >= 10 || pickup >= 1000
        val timeTxt = (if (t != null) "운행 " + t + "분" else "시간 미기록") + " · " + won(net) +
            (if (pm != null) " · 분당 " + pm.roundToInt() + "원" else "")
        val band = style.band

        // 스타일 밖 콜 — 모수에서 빠진 이유를 먼저 알려 준다
        if (band != null && bnd != band) {
            val coach = if (bnd == null) {
                "**$timeTxt** — 운행 시간이 아직 없어 ${style.shortName} 모수에서 뺐습니다. " +
                    "요금·거리로는 거리대를 짐작하지 않습니다 — 운행 시작·완료가 찍히면 다시 계산됩니다."
            } else when (style) {
                RunStyle.BBANG ->
                    "**$timeTxt** — " + bnd.label + " 콜이라 삥 분석에서 뺐습니다. " +
                        (if (t != null && t >= 40) "이 한 건이면 삥 여러 건 회전을 놓친 셈입니다. " else "") +
                        (if (pickup >= 800) "배정후이동 ${fmtM(pickup)}까지 붙었습니다. " else "") +
                        "삥 위주로 도는 날엔 20분 넘는 콜은 회전 흐름을 끊으니 필요할 때만 잡으세요."
                RunStyle.SHORT ->
                    "**$timeTxt** — " + bnd.label + " 콜이라 단거리 분석에서 뺐습니다. " +
                        (if (bnd == RideBand.BBANG) "10분 이하 삥은 회전으로 메우는 쪽이 낫습니다."
                        else "20분이 넘는 콜은 단거리 흐름을 끊습니다 — 단거리 기준에선 뺐습니다.")
                RunStyle.MID ->
                    "**$timeTxt** — " + bnd.label + " 콜이라 중거리 분석에서 뺐습니다. " +
                        (if (bnd == RideBand.LONG) "40분 넘는 장콜 한 건이 하루 흐름을 끊습니다."
                        else "20분 이하 짧은 콜은 회전으로만 메워지니, 21~39분 콜이 뜰 시간대를 따로 잡는 게 좋습니다.")
                else ->
                    "**$timeTxt** — " + bnd.label + " 콜이라 장거리 분석에서 뺐습니다. " +
                        (if (bnd == RideBand.MID) "21~39분 중거리는 40분에 못 미쳐 장거리 기준에선 제외했습니다."
                        else "40분 이상 콜만 모아 보려면 짧은 콜은 대기 시간을 뺏습니다.")
            }
            return RideAdvice(
                badge = AiBadge(AiBadge.OUT, "➖ " + style.shortName + " 밖"),
                coach = coach,
                advice = if (bnd == null) "운행 시간이 없어 분류에서 뺀 콜입니다. 운행 시작·완료가 찍히면 다시 계산됩니다."
                else "고른 스타일 밖이라 분석에서 뺀 콜입니다. 스타일을 바꾸면 다시 계산됩니다."
            )
        }

        return when (style) {
            RunStyle.BBANG -> {
                // 삥은 회전 — 같은 동네 5~10분이 최고, 다음 콜까지의 공백과 배정후이동이 곧 손실
                val sameD = sameDongOf(e)
                when {
                    isQuickBbang(e) && (wv == null || wv < 15) -> RideAdvice(
                        AiBadge(AiBadge.QUICK, "💎 삥 중 삥"),
                        "**$timeTxt** — " +
                            (if (sameD.isNotBlank()) "같은 동네 **$sameD→$sameD** 회전"
                            else "5분 이내 초단거리") +
                            (if (wv != null) " · 다음 콜까지 ${wv}분" else "") +
                            ". 업소↔업소는 발렛이 주차를 맡아 주차·복귀 로스가 없으니, 삥은 이런 회전을 끊김 없이 이어 붙이는 게 답입니다.",
                        (if (t != null) "${t}분 빠른 회전" else "빠른 회전") +
                            (if (pm != null && pm > 0) "(${won(pm.roundToInt())}/분)" else "") +
                            ". 지금 동네 회전 흐름이 좋습니다 — 이대로 이어 붙이세요."
                    )
                    wv != null && wv >= 15 -> RideAdvice(
                        AiBadge(AiBadge.WAIT, "⏱ 공백"),
                        "**다음 콜까지 ${wv}분** — 삥은 20분 콜 두 건 값이 공백으로 날아갑니다. " +
                            (if (idle >= 0.5) "게다가 자리이동 ${one(idle)}km — 아파트·주거지 하차는 주차·출차에 5~10분이 더 붙어 복귀 로스가 납니다. " else "") +
                            (if (alt != null) "같은 시각 **${alt.dong}** 쪽이 회전이 빨랐습니다 — 완료 후 그쪽${josaRo(alt.dong)} 붙으세요."
                            else "완료 후 대기 짧은 자리로 미리 움직이세요."),
                        "앞 대기가 **${wv}분** 길었습니다. 10분 넘게 콜이 없으면 인근 거점으로 바로 자리를 옮기세요."
                    )
                    mv >= 8 || pickup >= 800 -> RideAdvice(
                        AiBadge(AiBadge.MOVE, "🚗 이동김"),
                        "**배정후이동 ${mv}분" + (if (pickup > 0) " · ${fmtM(pickup)}" else "") +
                            "** — 삥 한 건 값이 이동에서 빠졌습니다. 500m 넘는 콜은 다음 콜을 놓칩니다.",
                        "배정후이동 " + (if (mv > 0) "**${mv}분**" else "김") +
                            (if (pickup > 0) "(${fmtM(pickup)})" else "") +
                            " — 이동이 길면 다음 콜을 놓칩니다. 500m 넘는 콜은 요금을 보고 잡으세요."
                    )
                    pm != null && medPerMin > 0 && pm >= medPerMin * 1.1 -> RideAdvice(
                        AiBadge(AiBadge.GOOD, "👍 회전굿"),
                        "**$timeTxt** — 삥 평균(${medPerMin}원/분)보다 ${((pm / medPerMin - 1) * 100).roundToInt()}% 높은 회전입니다. " +
                            (if (wv != null) "다음 콜까지 ${wv}분. " else "") + "이 자리·시간대를 기억하세요.",
                        "${won(pm.roundToInt())}/분 — 하루 평균보다 높은 알짜 콜입니다. 이 자리·시간대를 기억하세요."
                    )
                    else -> RideAdvice(
                        AiBadge(AiBadge.PLAIN, "⚡ 삥"),
                        "**$timeTxt** — 10분 이하 회전 콜" + (if (wv != null) ", 다음 콜까지 ${wv}분" else "") + ". 무난한 삥 회전입니다.",
                        (if (t != null) "${t}분 회전" else "회전") +
                            (if (pm != null && pm > 0) " · ${won(pm.roundToInt())}/분" else "") + ". 무난하게 지나간 콜입니다."
                    )
                }
            }

            RunStyle.SHORT -> when {
                wv != null && wv >= 20 -> RideAdvice(
                    AiBadge(AiBadge.WAIT, "⏱ 연계끊김"),
                    "**다음 콜까지 ${wv}분** — 11~20분 단거리 한 건을 대기로 반납한 셈입니다. " +
                        (if (alt != null) "**${alt.dong}** 쪽 대기가 더 짧았습니다." else "완료 후 대기 짧은 권역으로 붙으세요."),
                    "앞뒤 콜 연결이 끊겼습니다. 다음 콜이 뜰 만한 거점을 미리 정해 두세요."
                )
                mv >= 10 || pickup >= 1000 -> RideAdvice(
                    AiBadge(AiBadge.MOVE, "🚗 이동김"),
                    "**배정후이동 ${mv}분" + (if (pickup > 0) " · ${fmtM(pickup)}" else "") +
                        "** — 단거리 한 건 값이 이동에서 빠졌습니다. 500m 넘는 콜은 다음 콜을 놓칩니다.",
                    "배정후이동 " + (if (mv > 0) "**${mv}분**" else "김") +
                        (if (pickup > 0) "(${fmtM(pickup)})" else "") +
                        " — 이동이 길면 다음 콜을 놓칩니다. 500m 넘는 콜은 요금을 보고 잡으세요."
                )
                pm != null && medPerMin > 0 && pm >= medPerMin * 1.1 -> RideAdvice(
                    AiBadge(AiBadge.GOOD, "👍 단거리 알짜"),
                    "**$timeTxt** — 단거리 평균(${medPerMin}원/분)보다 ${((pm / medPerMin - 1) * 100).roundToInt()}% 높은 회전입니다. " +
                        (if (wv != null) "다음 콜까지 ${wv}분. " else "") + "이 자리·시간대를 기억하세요.",
                    "${won(pm.roundToInt())}/분 — 하루 평균보다 높은 알짜 콜입니다. 이 자리·시간대를 기억하세요."
                )
                else -> RideAdvice(
                    AiBadge(AiBadge.PLAIN, "🏃 단거리"),
                    "**$timeTxt** — 11~20분 단거리 콜" + (if (wv != null) ", 다음 콜까지 ${wv}분" else "") + ". 무난하게 지나간 콜입니다.",
                    (if (t != null) "${t}분 운행" else "운행") +
                        (if (pm != null && pm > 0) " · ${won(pm.roundToInt())}/분" else "") + ". 무난하게 지나간 콜입니다."
                )
            }

            RunStyle.MID -> when {
                wv != null && wv >= 20 -> RideAdvice(
                    AiBadge(AiBadge.WAIT, "⏱ 연계끊김"),
                    "**다음 콜까지 ${wv}분** — ${won(net)} 중거리 콜 하나를 대기로 반납한 셈입니다. " +
                        (if (alt != null) "**${alt.dong}** 쪽 대기가 더 짧았습니다." else "완료 후 대기 짧은 권역으로 붙으세요."),
                    "앞뒤 콜 연결이 끊겼습니다. 다음 콜이 뜰 만한 거점을 미리 정해 두세요."
                )
                pm != null && medPerMin > 0 && pm >= medPerMin * 1.05 -> RideAdvice(
                    AiBadge(AiBadge.GOOD, "🎯 중거리 알짜"),
                    "**$timeTxt** — 21~39분 중거리 중 분당 수익이 좋은 콜입니다. " +
                        (if (wv != null) "다음 콜까지 ${wv}분 — 연계도 좋습니다." else "완료 동네에서 다음 콜을 잡으세요."),
                    "${won(pm.roundToInt())}/분 — 중거리 평균(${medPerMin}원/분)보다 높은 알짜 콜입니다. 이 자리·시간대를 기억하세요."
                )
                else -> RideAdvice(
                    AiBadge(AiBadge.PLAIN, "🚗 중거리"),
                    "**$timeTxt**" + (if (wv != null) " · 다음 콜까지 ${wv}분" else "") + " — 21~39분 중거리 중 무난한 콜입니다.",
                    "무난하게 지나간 중거리 콜입니다" + (if (pm != null && pm > 0) " (분당 ${won(pm.roundToInt())})" else "") + "."
                )
            }

            RunStyle.LONG -> when {
                (wv != null && wv >= 25) || idle >= 4 -> RideAdvice(
                    AiBadge(AiBadge.MOVE, "🏝 고립"),
                    "**하차 후 " + (if (wv != null) "${wv}분 대기" else "대기") +
                        (if (idle >= 0.3) " · 자리이동 ${one(idle)}km" else "") +
                        "** — 외곽 하차 뒤 복귀 콜이 없으면 단가가 그대로 깎입니다. 하차 전에 복귀 동선을 정하세요.",
                    "하차 뒤 복귀가 늦은 자리입니다. 다음 장콜을 잡기 전에 복귀 동선부터 정해 두세요."
                )
                net >= 35000 || (pm != null && medPerMin > 0 && pm >= medPerMin * 1.05) -> RideAdvice(
                    AiBadge(AiBadge.GOOD, "💎 고단가"),
                    "**$timeTxt** — 장거리 ${won(net)} · 복귀 대기 " + (if (wv != null) "${wv}분" else "짧음") + ". 40분 이상 콜 중 건당 단가가 좋은 쪽입니다.",
                    "${won(net)} 장거리 — 건당 단가가 좋습니다. 이 시간대·출발 권역을 기억하세요."
                )
                else -> RideAdvice(
                    AiBadge(AiBadge.PLAIN, "🛣 장거리"),
                    "**$timeTxt** — 40분 이상 콜 중에선 단가가 낮은 쪽입니다. 건당 ${won(net)}을 기준으로 잡으세요.",
                    "40분 이상 장거리 중에선 단가가 낮은 편입니다. 건당 ${won(net)}을 최저선으로 두고 잡으세요."
                )
            }

            RunStyle.MIX -> when {
                longWait || bigIdle -> {
                    val bits = ArrayList<String>()
                    if (longWait) bits.add("대기 ${wv}분")
                    if (idle >= 0.3) bits.add("자리이동 ${one(idle)}km")
                    val coach = "**${bits.joinToString(" · ")}** — " + when {
                        alt != null && alt.avgWait < maxOf(6, (wv ?: 30) - 5) ->
                            "같은 시각 **${alt.dong}** 권역이 평균 대기 ${alt.avgWait}분으로 회전이 빨랐습니다. 다음엔 완료 후 그쪽${josaRo(alt.dong)} 붙으세요."
                        idle >= 1.0 -> "공차로 ${one(idle)}km 움직인 값이 대기보다 컸습니다. 첫 콜은 이동 없이 현위치에서 기다리는 편이 유리합니다."
                        else -> "그 자리에서 기다린 편이 나았습니다(내 일지 표본 기준)."
                    }
                    val advice = if (wv != null && wv >= 15)
                        "앞 대기가 **${wv}분** 길었습니다. 10분 넘게 콜이 없으면 인근 거점으로 바로 자리를 옮기세요."
                    else "앞뒤 콜 연결이 끊겼습니다. 다음 콜이 뜰 만한 거점을 미리 정해 두세요."
                    RideAdvice(AiBadge(AiBadge.WAIT, "⏱ 대기김"), coach, advice)
                }
                longMove -> {
                    val drop = if (pm != null && medPerMin > 0) ((1 - pm / medPerMin) * 100).roundToInt() else null
                    val coach = "**배정후이동 ${mv}분" + (if (pickup > 0) " · ${fmtM(pickup)}" else "") + "** 소모 — " +
                        (if (drop != null && drop > 0) "하루 평균보다 분당 수익이 **${drop}%** 낮았습니다. " else "") +
                        "근거리 콜 대비 손해라, 이동 10분 넘는 콜은 요금이 충분한지 보고 잡는 게 좋습니다."
                    val advice = "배정후이동 " + (if (mv > 0) "**${mv}분**" else "김") +
                        (if (pickup > 0) "(${fmtM(pickup)})" else "") +
                        " — 이동이 길면 다음 콜을 놓칩니다. 500m 넘는 콜은 요금을 보고 잡으세요."
                    RideAdvice(AiBadge(AiBadge.MOVE, "🚗 이동김"), coach, advice)
                }
                pm != null && medPerMin > 0 && pm >= medPerMin * 1.15 && (wv == null || wv <= 10) -> RideAdvice(
                    AiBadge(AiBadge.GOOD, "👍 알짜"),
                    "**${pm.roundToInt()}원/분** — 하루 평균 ${medPerMin}원/분보다 ${((pm / medPerMin - 1) * 100).roundToInt()}% 높은 알짜 콜(${e.gradeLabel().ifBlank { "일반" }} · ${e.appLabel()}). 이 시간대·자리를 기억해 두세요.",
                    "${won(pm.roundToInt())}/분 — 하루 평균보다 높은 알짜 콜입니다. 이 자리·시간대를 기억하세요."
                )
                else -> RideAdvice(
                    null,
                    "무난하게 지나간 콜입니다" + (if (pm != null) " (분당 ${pm.roundToInt()}원)" else "") + ".",
                    if (t != null) "${t}분 회전" + (if (pm != null && pm > 0) " · ${won(pm.roundToInt())}/분" else "") + ". 무난하게 지나간 콜입니다."
                    else if (index == 0) "첫 콜입니다. 시간·거리를 넣으면 회전·분당 분석이 채워집니다."
                    else "시간·거리를 넣으면 이 콜의 회전·분당 분석이 채워집니다."
                )
            }
        }
    }

    private fun bandsOf(pop: List<RideEntry>, waitOf: Map<String, Int?>): List<BandStat> {
        data class Acc(var count: Int = 0, var net: Int = 0, var wait: Int = 0, var first: Long = 0, var last: Long = 0)
        val acc = HashMap<Int, Acc>()
        for (e in pop) {
            val hour = hourOf(e.acceptedAt)
            val a = acc.getOrPut(hour / 2) { Acc() }
            a.count++
            a.net += e.net
            a.wait += waitOf[e.id] ?: 0
            if (a.first == 0L) a.first = e.acceptedAt
            if (e.endAt > a.last) a.last = e.endAt
        }
        return acc.entries.sortedBy { it.key }.map { (slot, a) ->
            val h = slot * 2
            val min = maxOf(5, ((a.last - a.first) / 60_000L).toInt())
            BandStat(
                hour = h,
                label = String.format(Locale.KOREA, "%02d~%02d시", h, h + 2),
                count = a.count,
                net = a.net,
                wait = a.wait,
                perHour = if (min > 0) (a.net * 60.0 / min).roundToInt() else 0
            )
        }
    }

    private fun dongsOf(pop: List<RideEntry>, waitOf: Map<String, Int?>, style: RunStyle): List<DongStat> {
        data class Acc(
            val dong: String,
            var count: Int = 0, var net: Int = 0,
            val waits: MutableList<Int> = ArrayList(),
            var same: Int = 0,
            val sameWaits: MutableList<Int> = ArrayList(),
            val sameRuns: MutableList<Int> = ArrayList()
        )
        val map = LinkedHashMap<String, Acc>()
        for (e in pop) {
            val wv = waitOf[e.id]
            val dong = dongOf(e.origin).ifBlank { dongOf(e.destination) }
            if (dong.isBlank()) continue
            val a = map.getOrPut(dong) { Acc(dong) }
            a.count++
            a.net += e.net
            if (wv != null) a.waits.add(wv)
            if (sameDongOf(e).isNotBlank()) {
                a.same++
                if (wv != null) a.sameWaits.add(wv)
                e.rideMin?.let { a.sameRuns.add(it) }
            }
        }
        val list = map.values.map { a ->
            DongStat(
                dong = a.dong,
                count = a.count,
                sameCount = a.same,
                avgWait = if (a.waits.isEmpty()) 0 else a.waits.average().roundToInt(),
                sameWait = if (a.sameWaits.isEmpty()) 0 else a.sameWaits.average().roundToInt(),
                sameRun = if (a.sameRuns.isEmpty()) 0 else a.sameRuns.average().roundToInt(),
                maxWait = a.waits.maxOrNull() ?: 0,
                avgNet = (a.net.toDouble() / a.count).roundToInt()
            )
        }
        return if (style == RunStyle.BBANG) {
            list.sortedWith(compareByDescending<DongStat> { it.sameCount }.thenByDescending { it.count }.thenBy { it.avgWait })
        } else {
            list.sortedWith(compareByDescending<DongStat> { it.count }.thenBy { it.avgWait })
        }
    }

    private fun gradesOf(pop: List<RideEntry>, waitOf: Map<String, Int?>): List<GradeStat> {
        data class Acc(
            val app: String, val grade: String,
            var count: Int = 0, var net: Int = 0, var min: Int = 0,
            var move: Int = 0, var total: Int = 0, var pickup: Double = 0.0, var wait: Int = 0
        )
        val map = HashMap<String, Acc>()
        for (e in pop) {
            val gid = if (e.grade.isBlank()) CallType.NORMAL.id else CallType.fromId(e.grade).id
            val a = map.getOrPut(e.app + "|" + gid) { Acc(e.app, gid) }
            a.count++
            a.net += e.net
            val tm = e.totalMin ?: e.rideMin ?: 0
            a.min += tm
            a.total += tm
            a.move += e.moveMin ?: 0
            a.pickup += (e.pickupDistM ?: 0) / 1000.0
            a.wait += waitOf[e.id] ?: 0
        }
        return map.values.map { a ->
            GradeStat(
                app = a.app,
                grade = a.grade,
                count = a.count,
                net = a.net,
                min = a.min,
                move = a.move,
                total = a.total,
                pickupKm = a.pickup,
                wait = a.wait,
                avgNet = (a.net.toDouble() / a.count).roundToInt(),
                perMin = if (a.min > 0) a.net.toDouble() / a.min else null,
                moveRatio = if (a.total > 0) a.move.toDouble() / a.total else null,
                avgWait = (a.wait.toDouble() / a.count).roundToInt()
            )
        }.sortedWith(compareByDescending<GradeStat> { it.perMin ?: 0.0 }.thenByDescending { it.count })
    }

    /** 대기 길었던 콜에 "그때 어디로 갔어야 했나" — 내 일지의 이웃 동네 중 대기가 짧은 곳. */
    private fun altDongFor(ride: RideEntry, dongs: List<DongStat>): DongStat? {
        val here = dongOf(ride.origin).ifBlank { dongOf(ride.destination) }
        return dongs.filter { it.count >= 1 && it.dong != here }.minByOrNull { it.avgWait }
    }

    private fun strategyOf(
        style: RunStyle,
        pop: List<RideEntry>,
        st: ShiftStats,
        bands: List<BandStat>,
        dongs: List<DongStat>,
        grades: List<GradeStat>,
        waitOf: Map<String, Int?>,
        medPerMin: Int,
        avgNet: Int,
        avgGap: Int?,
        popPickupM: Int,
        incCount: Int
    ): List<String> {
        val out = ArrayList<String>()
        val active = bands.sortedByDescending { it.perHour }
        val bestBand = active.firstOrNull()
        val worstBand = if (active.size > 1) active.last() else null
        val mostBand = bands.sortedWith(compareByDescending<BandStat> { it.count }.thenBy { it.wait }).firstOrNull()
        val topDong = dongs.firstOrNull()
        val slowDong = dongs.maxByOrNull { it.avgWait }
        val longWaitRides = pop.filter { (waitOf[it.id] ?: 0) >= 20 }
        val longWaitMin = longWaitRides.sumOf { waitOf[it.id] ?: 0 }
        val bestGrade = grades.firstOrNull { it.count >= 1 && it.perMin != null }
        val worstGrade = if (grades.size > 1) grades.last() else null
        val cutCount = incCount - pop.size

        when (style) {
            RunStyle.BBANG -> {
                val sameTop = dongs.sortedWith(compareByDescending<DongStat> { it.sameCount }.thenByDescending { it.count }).firstOrNull()
                if (sameTop != null && sameTop.sameCount > 0) {
                    out.add("**${sameTop.dong}**이 같은 동네 삥 회전 1순위 — 같은 동네 **${sameTop.sameCount}건**(삥 ${sameTop.count}건 중)" +
                        (if (sameTop.sameRun > 0) " · 평균 운행 ${sameTop.sameRun}분" else "") +
                        " · 평균 대기 ${sameTop.avgWait}분. 업소↔업소는 발렛이 주차를 맡아 주차·복귀 로스 없이, 여기서 잡고 이 자리로 돌아오세요.")
                } else if (topDong != null) {
                    out.add("**${topDong.dong}**에서 삥 ${topDong.count}건 · 평균 대기 ${topDong.avgWait}분" +
                        (if (topDong.avgNet != 0) " · 평균 ${won(topDong.avgNet)}" else "") +
                        " — 삥 콜이 가장 많이 나오는 자리입니다. 완료 후 이 자리로 돌아오세요.")
                }
                if (mostBand != null) {
                    out.add("**${mostBand.label}**에 삥 콜 ${mostBand.count}건" +
                        (if (mostBand.perHour != 0) " · 시간당 ${won(mostBand.perHour)}" else "") +
                        " — 이 시간대에 대기를 걸어 두면 회전이 붙습니다.")
                }
                if (pop.size > 0 && pop.count { isQuickBbang(it) } > 0) {
                    out.add("같은 동네 회전·**5분 이내 초단거리 삥 ${pop.count { isQuickBbang(it) }}건** — 상권(업소↔업소) 회전은 발렛이 주차를 맡아 로스가 없습니다. 이 회전을 몇 번 이어 붙이느냐가 삥의 수익입니다.")
                } else {
                    out.add("오늘은 같은 동네 회전·5분 이내 초단거리 삥이 **0건** — 짧은 콜은 나왔지만 권역을 넘나들었습니다. 청담·신사처럼 같은 상권으로 돌아오는 자리를 먼저 잡으세요.")
                }
                val homeLoss = pop.filter { (waitOf[it.id] ?: 0) >= 15 || (it.idleDistKm ?: 0.0) >= 1.5 }
                if (homeLoss.isNotEmpty()) {
                    val hw = homeLoss.sumOf { waitOf[it.id] ?: 0 }
                    out.add("대기·자리이동이 길어진 **${homeLoss.size}건**은 대개 주거지(아파트) 하차 구간입니다 — 주차·출차와 복귀에 ${hw}분 이상이 붙어 삥 회전을 끊습니다. 야간엔 상권 콜 위주로 도세요.")
                } else if (avgGap != null && avgGap >= 10) {
                    out.add("콜 사이 공백 평균 **${avgGap}분** · 배정후이동 평균 **${fmtM(popPickupM)}** — 삥은 공백이 곧 손실입니다. 500m 넘는 콜은 회전을 끊습니다.")
                } else if (cutCount > 0) {
                    out.add("삥 밖 **${cutCount}건**은 분석에서 뺐습니다 — 삥 회전은 10분 이하 콜만 모아야 정확합니다. 배정후이동 평균 **${fmtM(popPickupM)}**.")
                }
            }

            RunStyle.SHORT -> {
                if (topDong != null) {
                    out.add("**${topDong.dong}**에서 단거리 ${topDong.count}건 · 평균 대기 ${topDong.avgWait}분 — 11~20분 콜을 이어 받기 좋은 권역입니다.")
                }
                if (mostBand != null) {
                    out.add("**${mostBand.label}**에 단거리 ${mostBand.count}건 · 건당 ${won(avgNet)} — 이 시간대에 11~20분 콜이 몰립니다.")
                }
                if (bestGrade != null && bestGrade.perMin != null) {
                    out.add("**${bestGrade.appLabel()} ${bestGrade.gradeLabel()}** 분당 ${bestGrade.perMin.roundToInt()}원 · ${bestGrade.count}건 — 단거리는 회전이 빨라 다음 콜과 이어 붙이는 게 값이 남습니다.")
                }
                if (avgGap != null) {
                    out.add("콜 사이 평균 공백 **${avgGap}분**" +
                        (if (slowDong != null && slowDong.avgWait > avgGap + 8) " · ${slowDong.dong}은 ${slowDong.avgWait}분" else "") +
                        " — 완료 동네에서 다음 콜이 잡혀야 단거리 회전이 살아납니다.")
                }
            }

            RunStyle.MID -> {
                if (topDong != null) {
                    out.add("**${topDong.dong}**에서 중거리 ${topDong.count}건 · 평균 대기 ${topDong.avgWait}분 — 완료 후 다시 붙기 좋은 권역입니다.")
                }
                if (mostBand != null) {
                    out.add("**${mostBand.label}**에 21~39분 중거리 ${mostBand.count}건 · 건당 ${won(avgNet)} — 이 시간대에 중거리 콜이 몰립니다.")
                }
                if (bestGrade != null && bestGrade.perMin != null) {
                    out.add("**${bestGrade.appLabel()} ${bestGrade.gradeLabel()}** 분당 ${bestGrade.perMin.roundToInt()}원 · ${bestGrade.count}건 — 중거리는 다음 콜로 이어지는 등급을 골라야 값이 남습니다.")
                }
                if (avgGap != null) {
                    out.add("콜 사이 평균 공백 **${avgGap}분**" +
                        (if (slowDong != null && slowDong.avgWait > avgGap + 8) " · ${slowDong.dong}은 ${slowDong.avgWait}분" else "") +
                        " — 완료 동네에서 다음 콜이 잡혀야 중거리 단가가 살아납니다.")
                }
            }

            RunStyle.LONG -> {
                if (mostBand != null) {
                    out.add("**${mostBand.label}** 장거리 ${mostBand.count}건 · 건당 ${won(avgNet)} — 고단가 콜이 뜨는 시간대입니다.")
                }
                if (topDong != null) {
                    out.add("**${topDong.dong}** 하차 ${topDong.count}건 · 다음 콜까지 ${topDong.avgWait}분 — 이 동네 복귀 콜이 얼마나 빨리 오는지 기억하세요.")
                }
                val iso = pop.filter { (waitOf[it.id] ?: 0) >= 25 || (it.idleDistKm ?: 0.0) >= 4 }
                if (iso.isNotEmpty()) {
                    val isoMin = iso.sumOf { waitOf[it.id] ?: 0 }
                    out.add("하차 후 25분 이상 대기·자리이동 **${iso.size}건(${isoMin}분)** — 외곽 하차 전에 복귀 동선을 정하고, 복귀 콜이 드문 곳이면 요금을 더 보세요.")
                } else {
                    out.add("오늘 장거리 하차 후 대기는 길지 않았습니다 — 복귀 동선이 살아 있는 권역으로 떨어졌습니다.")
                }
                if (medPerMin > 0) {
                    out.add("분당 **${medPerMin}원** · 건당 **${won(avgNet)}** — 장거리는 분당보다 건당으로 보세요. 저단가 등급(제휴·저단가) 장거리는 피하는 게 낫습니다.")
                }
            }

            RunStyle.MIX -> {
                if (bestBand != null) {
                    var line = "**${bestBand.label}** 시간당 ${won(bestBand.perHour)}(${bestBand.count}건)"
                    if (worstBand != null) line += " vs **${worstBand.label}** ${won(worstBand.perHour)} — ${bestBand.label}에 승부를 거세요."
                    out.add(line)
                }
                if (topDong != null && slowDong != null && slowDong.dong != topDong.dong) {
                    out.add("완료 후 **${topDong.dong}**(대기 ${topDong.avgWait}분) vs **${slowDong.dong}**(${slowDong.avgWait}분) — ${slowDong.dong}에서 길게 서지 말고 ${topDong.dong}${josaRo(topDong.dong)} 자리를 옮기세요.")
                } else if (topDong != null) {
                    out.add("완료 후 **${topDong.dong}**에서 다음 콜이 평균 ${topDong.avgWait}분 만에 잡혔습니다.")
                }
                if (bestGrade != null && bestGrade.perMin != null) {
                    var line = "**${bestGrade.appLabel()} ${bestGrade.gradeLabel()}** 분당 ${bestGrade.perMin.roundToInt()}원(${bestGrade.count}건, 배정후이동 ${((bestGrade.moveRatio ?: 0.0) * 100).roundToInt()}%)"
                    if (worstGrade != null) {
                        line += " · **${worstGrade.appLabel()} ${worstGrade.gradeLabel()}** 분당 ${(worstGrade.perMin ?: 0.0).roundToInt()}원"
                    }
                    line += " — 단가가 낮은 등급은 이동이 긴 콜을 피하세요."
                    out.add(line)
                }
                if (longWaitRides.isNotEmpty()) {
                    val pct = if (st.workMin > 0) (longWaitMin.toDouble() / st.workMin * 100).roundToInt() else 0
                    out.add("20분 이상 대기 **${longWaitRides.size}건 · ${longWaitMin}분**(근무의 ${pct}%) — 첫 콜 전 공차 이동을 줄이고 " +
                        (if (topDong != null) "${topDong.dong} 쪽에서 시작하세요." else "대기 짧은 자리로 먼저 붙으세요."))
                }
                if (st.idleKm >= 3) {
                    out.add("자리이동 합계 **${fmtKm(st.idleKm)}** — 공차 이동을 1km 줄일 때마다 시간당 수익이 조금씩 올라갑니다.")
                }
            }
        }
        return out
    }

    // ------------------------------------------------------- 종합 분석표(표 맨 아래)

    /** 표 맨 아래 `📊 종합 분석표` 한 줄 — 왼쪽 이름표(칸) + 오른쪽 설명(칸). */
    data class SummaryRow(val key: String, val body: String)

    /**
     * `📊 종합 분석표` 의 다섯 줄 — ① 핵심 지표 ② 잘된 구간 공백 원인 ③ 오늘 총평 다음 전략.
     * 전부 기기 안 기록으로만 계산한다(API 토큰·크레딧 0원). [dayLabel] 은 `12/10 (목)` 같은 머리표.
     */
    fun summaryRows(an: DayAnalysis, dayLabel: String): List<SummaryRow> {
        if (an.dayCount == 0) {
            return listOf(
                SummaryRow("기록 없음", "이 근무일 콜이 쌓이면 시간당 순수익·공백 원인·다음 전략을 여기 한 표로 정리합니다.")
            )
        }
        if (an.empty) {
            return listOf(
                SummaryRow("기준 밖", "이 근무일 **${an.dayCount}건** 중 고른 스타일 콜이 **0건**입니다. 스타일을 바꾸면 다시 계산합니다.")
            )
        }
        val st = an.stats
        val count = st.count
        val avgWait = if (count > 0) (st.waitMin.toDouble() / count).roundToInt() else 0
        val turn = if (st.workMin > 0) count / (st.workMin / 60.0) else null
        val bands = an.bands
        val bestBand = bands.maxByOrNull { it.perHour }
        val worstBand = if (bands.size > 1) bands.maxByOrNull { it.wait } else null
        val topDong = an.dongs.firstOrNull()
        val slowDong = if (an.dongs.size > 1) an.dongs.maxByOrNull { it.avgWait } else null
        val waitPct = if (st.workMin > 0) (st.waitMin.toDouble() / st.workMin * 100).roundToInt() else 0

        val key = "시간당 **${won(st.perHour)}** · 평균 대기 **${avgWait}분** · 회전율 **" +
            (if (turn != null) one(turn) + "건/시간" else "—") + "**" +
            (if (count > 0) " (대기 ${waitPct}%)" else "")

        val good = ArrayList<String>()
        if (bestBand != null && bestBand.perHour != 0) {
            good.add("**${bestBand.label}** ${won(bestBand.perHour)}(${bestBand.count}건)")
        }
        if (topDong != null) {
            good.add("**${topDong.dong}** ${topDong.count}건 · 평균 대기 ${topDong.avgWait}분")
        }

        val gap = ArrayList<String>()
        if (worstBand != null && worstBand.wait > 0) gap.add("**${worstBand.label}** 대기 ${worstBand.wait}분")
        if (slowDong != null && (topDong == null || slowDong.dong != topDong.dong)) {
            gap.add("**${slowDong.dong}** 평균 대기 ${slowDong.avgWait}분")
        }

        val verdict = "**${count}건** · 순수익 **${won(st.net)}** · 근무 ${hm(st.workMin)} — 대기가 근무의 **${waitPct}%**" +
            (if (waitPct >= 30) "로 길었습니다. 대기 짧은 거점으로 옮기는 게 이득입니다." else "로 무난했습니다.")

        val strat = an.strategy.take(3).mapIndexed { i, line -> (i + 1).toString() + ") " + line }.joinToString("\n")

        return listOf(
            SummaryRow("① 핵심 지표", key),
            SummaryRow("② 잘된 구간", if (good.isEmpty()) "아직 비교할 구간이 없습니다." else good.joinToString(" · ")),
            SummaryRow("공백 원인", if (gap.isEmpty()) "눈에 띄는 공백이 없습니다." else gap.joinToString(" · ")),
            SummaryRow("③ 오늘 총평", verdict),
            SummaryRow("다음 전략", strat.ifBlank { "콜이 더 쌓이면 다음 근무 전략을 정리해 드립니다." })
        )
    }

    // ---------------------------------------------------------------- 숫자/표기

    fun won(value: Int): String = wonFmt.format(value) + "원"

    fun fmtM(meters: Int): String =
        if (meters >= 1000) String.format(Locale.KOREA, "%.1fkm", meters / 1000.0) else meters.toString() + "m"

    fun fmtKm(km: Double): String = String.format(Locale.KOREA, "%.1f", km) + "km"

    fun hm(minutes: Int): String {
        val m = maxOf(0, minutes)
        if (m < 60) return m.toString() + "분"
        val h = m / 60
        val rest = m % 60
        return if (rest > 0) h.toString() + "시간 " + rest + "분" else h.toString() + "시간"
    }

    private fun one(value: Double): String =
        if (abs(value % 1.0) < 1e-9) value.roundToInt().toString()
        else String.format(Locale.KOREA, "%.1f", value)

    private fun hourOf(ms: Long): Int =
        Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.HOUR_OF_DAY)

    fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val s = values.sorted()
        val m = s.size / 2
        return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2.0
    }

    /** `**…**` 강조 표시를 뺀 순수 문장 — 테스트·접근성/공유용. */
    fun plain(text: String): String = text.replace("**", "")

    /** 어제(직전 근무일) 대비 — 오늘과 '같은 시각까지'의 순수익을 견준다. */
    fun compareToPrevious(
        all: List<RideEntry>,
        viewShift: String,
        todayNet: Int,
        nowMs: Long = System.currentTimeMillis()
    ): ShiftVs {
        val keys = all.map { it.shiftDate }.distinct().sorted()
        val prevKey = keys.lastOrNull { it < viewShift } ?: return ShiftVs(null, 0, todayNet, false)
        val prev = all.filter { it.shiftDate == prevKey }
        val elapsedMin = if (viewShift == ShiftClock.shiftDate(nowMs)) {
            ((nowMs - ShiftClock.shiftStartMs(viewShift)) / 60_000L).toInt().coerceAtLeast(0)
        } else {
            24 * 60
        }
        val prevNet = ShiftCompare.netUntil(prev, prevKey, elapsedMin)
        return ShiftVs(prevKey, prevNet, todayNet - prevNet, prev.isNotEmpty())
    }

    /** 전일 대비 결과. [previousShift] 가 null 이면 비교할 근무일이 없다. */
    data class ShiftVs(
        val previousShift: String?,
        val previousNet: Int,
        val diff: Int,
        val previousHadRides: Boolean
    )
}
