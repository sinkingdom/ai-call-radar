package com.aicallradar.app

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.text.style.ForegroundColorSpan
import com.aicallradar.app.data.CallTypeSpans
import com.aicallradar.app.data.CallTypeStyle
import com.aicallradar.app.data.NearbyCall
import com.aicallradar.app.data.NearbyCallFormat
import com.aicallradar.app.data.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone

/**
 * 근처 콜 알림 문구·색(Spannable)·JSON 해석 검증.
 * 단위 테스트에 org.json 실제 구현이 필요해 Robolectric 으로 돌린다.
 *
 * 2026-12-08 사용자 요청: 제목·목록 앞의 점 이모지(⚪🔘🟢🔴🟡🩵)는 쓰지 않고,
 * 프리미엄(금)·일반(초록)·추천가(빨강)·귀가지원(청록) 네 등급 글자에만 색을 입힌다.
 *
 * 2026-12-09 사용자 요청: 알림을 3줄로 — ①`{거리}m 근방 · {앱이름} {등급} 콜 포착`
 * ②`{출발지} → {도착지}` ③`{금액P 또는 금액원(현금)} · {HH:mm}`.
 * 거리는 `680m`처럼 쉼표 없이, 1,000m 이상만 세 자리 쉼표.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NearbyCallTest {

    private val seoul: ZoneId = ZoneId.of("Asia/Seoul")

    /** 2026-12-09 12:34:00 KST */
    private val ts1234: Long = Instant.parse("2026-12-09T03:34:00Z").toEpochMilli()

    // ---------------------------------------------------------------- 1줄: 제목

    @Test
    fun titleHasDistanceAppAndType() {
        assertEquals(
            "320m 근방 · 카카오T 프리미엄 콜 포착",
            NearbyCallFormat.title(320, "vip", "프리미엄", "카카오T")
        )
    }

    @Test
    fun everyCallAppNameAppearsInTitle() {
        val expected = mapOf(
            "카카오T" to "320m 근방 · 카카오T 일반 콜 포착",
            "티맵" to "320m 근방 · 티맵 일반 콜 포착",
            "로지" to "320m 근방 · 로지 일반 콜 포착",
            "콜마너" to "320m 근방 · 콜마너 일반 콜 포착"
        )
        for ((app, text) in expected) {
            assertEquals(app, text, NearbyCallFormat.title(320, "normal", "일반", app))
        }
    }

    @Test
    fun titleFallsBackToKakaoWhenAppIsUnknown() {
        assertEquals(
            "320m 근방 · 카카오T 추천가 콜 포착",
            NearbyCallFormat.title(320, "rec", "추천가", "")
        )
    }

    @Test
    fun everyCallTypeHasItsOwnWordingWithoutEmoji() {
        val expected = mapOf(
            "partner" to "320m 근방 · 카카오T 제휴 콜 포착",
            "low" to "320m 근방 · 카카오T 저단가 콜 포착",
            "normal" to "320m 근방 · 카카오T 일반 콜 포착",
            "rec" to "320m 근방 · 카카오T 추천가 콜 포착",
            "vip" to "320m 근방 · 카카오T 프리미엄 콜 포착",
            "home" to "320m 근방 · 카카오T 귀가지원 콜 포착"
        )
        for ((type, text) in expected) {
            assertEquals(type, text, NearbyCallFormat.title(320, type, "", "카카오T"))
        }
    }

    @Test
    fun noTitleStartsWithALeadingEmoji() {
        val emojis = listOf("🟡", "🩵", "🔴", "🟢", "🔘", "⚪")
        for (type in listOf("partner", "low", "normal", "rec", "vip", "home")) {
            val title = NearbyCallFormat.title(320, type, "", "카카오T")
            assertTrue(type, title.startsWith("320m"))
            for (e in emojis) assertTrue(type, !title.contains(e))
        }
    }

    @Test
    fun titleFallsBackToKoreanLabelWhenTypeIdIsMissing() {
        assertEquals(
            "480m 근방 · 카카오T 추천가 콜 포착",
            NearbyCallFormat.title(482, "", "추천가", "카카오T")
        )
    }

    /** 티맵콜 — 등급 이름이 이미 '콜'로 끝나므로 `콜 콜`이 아니라 `티맵콜 포착`. */
    @Test
    fun tmapCallTitleDoesNotRepeatTheWordCall() {
        assertEquals(
            "320m 근방 · 티맵 티맵콜 포착",
            NearbyCallFormat.title(320, "tmapcall", "티맵콜", "티맵")
        )
        assertEquals(
            "320m 근방 · 티맵 제휴 콜 포착",
            NearbyCallFormat.title(320, "partner", "제휴", "티맵")
        )
    }

    /** 법인 — 로지·콜마너의 법인 콜은 금색 강조. */
    @Test
    fun corporateCallTitleUsesTheAppNameAndCallWord() {
        assertEquals(
            "680m 근방 · 로지 법인 콜 포착",
            NearbyCallFormat.title(680, "corp", "법인", "로지")
        )
        assertEquals(
            "680m 근방 · 콜마너 법인 콜 포착",
            NearbyCallFormat.title(680, "corp", "법인", "콜마너")
        )
    }

    @Test
    fun tmapCallAndCorporateGradesHaveTheirOwnColors() {
        assertEquals(0xFF38BDF8.toInt(), CallTypeStyle.colorInt("tmapcall"))
        assertEquals(0xFF0284C7.toInt(), CallTypeStyle.notificationColorInt("tmapcall"))
        assertEquals(0xFFF59E0B.toInt(), CallTypeStyle.colorInt("corp"))
        assertEquals(0xFFD97706.toInt(), CallTypeStyle.notificationColorInt("corp"))
    }

    // ---------------------------------------------------------------- 거리 표기

    @Test
    fun distanceIsRoundedToTenMeters() {
        assertEquals(320, NearbyCallFormat.roundedDistanceMeters(321))
        assertEquals(460, NearbyCallFormat.roundedDistanceMeters(455))
        assertEquals(40, NearbyCallFormat.roundedDistanceMeters(40))
        assertEquals(0, NearbyCallFormat.roundedDistanceMeters(-5))
    }

    /** 실기기 캡처에서 680m 가 6,80m 처럼 보이던 문제 — 세 자리 거리에는 쉼표가 붙지 않는다. */
    @Test
    fun threeDigitDistanceHasNoComma() {
        assertEquals("680m", NearbyCallFormat.distanceText(680))
        assertEquals("680m", NearbyCallFormat.distanceText(682))
        assertEquals("60m", NearbyCallFormat.distanceText(60))
        assertEquals("0m", NearbyCallFormat.distanceText(0))
        assertEquals("680m 근방 · 카카오T 프리미엄 콜 포착", NearbyCallFormat.title(680, "vip", "프리미엄", "카카오T"))
        assertTrue(!NearbyCallFormat.title(680, "vip", "프리미엄", "카카오T").contains("6,80"))
    }

    @Test
    fun onlyFourDigitDistanceGetsThousandsComma() {
        assertEquals("1,000m", NearbyCallFormat.distanceText(1000))
        assertEquals("1,200m", NearbyCallFormat.distanceText(1198))
        assertEquals("1,200m 근방 · 티맵 일반 콜 포착", NearbyCallFormat.title(1200, "normal", "일반", "티맵"))
    }

    // ------------------------------------------------------------ 2·3줄: 본문

    @Test
    fun routeLineIsOriginToDestination() {
        assertEquals("역삼 → 판교", NearbyCallFormat.route("역삼", "판교"))
    }

    @Test
    fun routeLineFallsBackWhenNamesAreMissing() {
        assertEquals("출발지 ? → 도착지 ?", NearbyCallFormat.route("", ""))
    }

    @Test
    fun fareLineShowsPrepaidFareAndTime() {
        assertEquals(
            "45,000P · 12:34",
            NearbyCallFormat.detail(45000, "P", ts1234, seoul)
        )
    }

    @Test
    fun fareLineShowsCashFareWithWon() {
        assertEquals(
            "38,000원(현금) · 12:34",
            NearbyCallFormat.detail(38000, "현금", ts1234, seoul)
        )
    }

    @Test
    fun fareLineWithoutTimestampKeepsFareOnly() {
        assertEquals("28,000P", NearbyCallFormat.detail(28000, "P", 0L, seoul))
    }

    @Test
    fun bodyIsRouteLineThenFareLine() {
        assertEquals(
            "역삼 → 판교\n45,000P · 12:34",
            NearbyCallFormat.body("역삼", "판교", 45000, "P", ts1234, seoul)
        )
        assertEquals(
            "대치 → 분당\n38,000원(현금) · 12:34",
            NearbyCallFormat.body("대치", "분당", 38000, "현금", ts1234, seoul)
        )
    }

    @Test
    fun timeIsReadInDeviceTimeZone() {
        // 같은 시각을 서울 기준으로 읽으면 12:34
        assertEquals("12:34", NearbyCallFormat.timeText(ts1234, seoul))
    }

    // ---------------------------------------------------------------- 색

    @Test
    fun onlyFourCallTypesAreHighlightedInApp() {
        assertEquals(0xFFF59E0B.toInt(), CallTypeStyle.colorInt("vip"))       // 프리미엄 금색
        assertEquals(0xFF22C55E.toInt(), CallTypeStyle.colorInt("normal"))    // 일반 초록
        assertEquals(0xFFEF4444.toInt(), CallTypeStyle.colorInt("rec"))       // 추천가 빨강
        assertEquals(0xFF06B6D4.toInt(), CallTypeStyle.colorInt("home"))      // 귀가지원 청록
    }

    @Test
    fun partnerAndLowGradeStayInDefaultTextColor() {
        assertNull(CallTypeStyle.colorInt("partner"))
        assertNull(CallTypeStyle.colorInt("low"))
        assertNull(CallTypeStyle.notificationColorInt("partner"))
        assertNull(CallTypeStyle.notificationColorInt("low"))
    }

    @Test
    fun notificationColorsAreDarkerForLightShade() {
        assertEquals(0xFF16A34A.toInt(), CallTypeStyle.notificationColorInt("normal"))
        assertEquals(0xFFDC2626.toInt(), CallTypeStyle.notificationColorInt("rec"))
        assertEquals(0xFFD97706.toInt(), CallTypeStyle.notificationColorInt("vip"))
        assertEquals(0xFF0891B2.toInt(), CallTypeStyle.notificationColorInt("home"))
    }

    @Test
    fun highlightedTypesAreTheSixHighlightedGrades() {
        val highlighted = listOf("partner", "low", "normal", "rec", "vip", "home", "tmapcall", "corp")
            .filter { CallTypeStyle.isHighlighted(it) }
        assertEquals(listOf("normal", "rec", "vip", "home", "tmapcall", "corp"), highlighted)
    }

    // ------------------------------------------------------- Spannable 색

    @Test
    fun notificationTitleColorsOnlyTheCallTypeText() {
        val call = NearbyCall.parseResponse(
            """{"ok":true,"calls":[{"fp":"f1","distance_m":320,"call_type":"프리미엄","type":"vip","app":"kakao",
               "origin":"역삼","destination":"판교","fare":45000,"payment_type":"P"}]}"""
        ).single()

        val title = CallTypeSpans.notificationTitle(call)
        assertEquals("320m 근방 · 카카오T 프리미엄 콜 포착", title.toString())

        val spans = title.getSpans(0, title.length, ForegroundColorSpan::class.java)
        assertEquals(1, spans.size)
        val span = spans[0]
        assertEquals(0xFFD97706.toInt(), span.foregroundColor)
        assertEquals(
            "프리미엄",
            title.subSequence(title.getSpanStart(span), title.getSpanEnd(span)).toString()
        )
    }

    @Test
    fun homeCareNotificationTitleIsColoredTeal() {
        val call = NearbyCall.parseResponse(
            """{"ok":true,"calls":[{"fp":"f2","distance_m":320,"call_type":"귀가지원","type":"home","app":"tmap",
               "origin":"대치","destination":"분당","fare":38000,"payment_type":"현금"}]}"""
        ).single()
        val title = CallTypeSpans.notificationTitle(call)
        assertEquals("320m 근방 · 티맵 귀가지원 콜 포착", title.toString())
        val span = title.getSpans(0, title.length, ForegroundColorSpan::class.java).single()
        assertEquals(0xFF0891B2.toInt(), span.foregroundColor)
        assertEquals("귀가지원", title.subSequence(title.getSpanStart(span), title.getSpanEnd(span)).toString())
    }

    @Test
    fun everyAppAndTypeCombinationIsColoredOnlyOnTheTypeName() {
        for ((app, name) in listOf("kakao" to "카카오T", "tmap" to "티맵", "logi" to "로지", "colma" to "콜마너")) {
            val call = NearbyCall.parseResponse(
                """{"ok":true,"calls":[{"fp":"f-$app","distance_m":680,"call_type":"추천가","type":"rec","app":"$app",
                   "origin":"선릉","destination":"강남","fare":28000,"payment_type":"P","ts":$ts1234}]}"""
            ).single()
            val title = CallTypeSpans.notificationTitle(call)
            assertEquals("680m 근방 · $name 추천가 콜 포착", title.toString())
            val span = title.getSpans(0, title.length, ForegroundColorSpan::class.java).single()
            assertEquals("추천가", title.subSequence(title.getSpanStart(span), title.getSpanEnd(span)).toString())
        }
    }

    @Test
    fun inAppLabelColorsTheCallTypeNameWithoutEmoji() {
        val label = CallTypeSpans.inAppLabel("vip", "프리미엄")
        assertEquals("프리미엄", label.toString())
        val span = label.getSpans(0, label.length, ForegroundColorSpan::class.java).single()
        assertEquals(0xFFF59E0B.toInt(), span.foregroundColor)
        assertEquals("프리미엄", label.subSequence(label.getSpanStart(span), label.getSpanEnd(span)).toString())
    }

    @Test
    fun everyHighlightedTypeGetsItsOwnInAppColoredLabel() {
        val expected = mapOf(
            "normal" to (0xFF22C55E.toInt() to "일반"),
            "rec" to (0xFFEF4444.toInt() to "추천가"),
            "vip" to (0xFFF59E0B.toInt() to "프리미엄"),
            "home" to (0xFF06B6D4.toInt() to "귀가지원")
        )
        for ((type, pair) in expected) {
            val (color, name) = pair
            val label = CallTypeSpans.inAppLabel(type, name)
            assertEquals(type, name, label.toString())
            val span = label.getSpans(0, label.length, ForegroundColorSpan::class.java).single()
            assertEquals(type, color, span.foregroundColor)
            assertEquals(type, name, label.subSequence(label.getSpanStart(span), label.getSpanEnd(span)).toString())
        }
    }

    @Test
    fun partnerAndLowInAppLabelsHaveNoColorSpan() {
        for ((type, name) in listOf("partner" to "제휴", "low" to "저단가")) {
            val label = CallTypeSpans.inAppLabel(type, name)
            assertEquals(type, name, label.toString())
            assertEquals(type, 0, label.getSpans(0, label.length, ForegroundColorSpan::class.java).size)
        }
    }

    @Test
    fun partnerNotificationTitleIsPlainText() {
        val call = NearbyCall.parseResponse(
            """{"ok":true,"calls":[{"fp":"f3","distance_m":320,"call_type":"제휴","type":"partner","app":"logi",
               "origin":"역삼","destination":"판교","fare":45000,"payment_type":"P"}]}"""
        ).single()
        val title = CallTypeSpans.notificationTitle(call)
        assertEquals("320m 근방 · 로지 제휴 콜 포착", title.toString())
        assertEquals(0, title.getSpans(0, title.length, ForegroundColorSpan::class.java).size)
    }

    @Test
    fun colorLabelLeavesTextUntouchedWhenLabelMissing() {
        val sp = CallTypeSpans.colorLabel("320m 근방", "프리미엄", 0xFF000000.toInt())
        assertEquals("320m 근방", sp.toString())
        assertEquals(0, sp.getSpans(0, sp.length, ForegroundColorSpan::class.java).size)
    }

    @Test
    fun tmapCallNotificationTitleColorsOnlyTmapCallText() {
        val call = NearbyCall.parseResponse(
            """{"ok":true,"calls":[{"fp":"f-tc","distance_m":320,"call_type":"티맵콜","type":"tmapcall","app":"tmap",
               "origin":"역삼","destination":"판교","fare":22000,"payment_type":"P"}]}"""
        ).single()
        val title = CallTypeSpans.notificationTitle(call)
        assertEquals("320m 근방 · 티맵 티맵콜 포착", title.toString())
        val span = title.getSpans(0, title.length, ForegroundColorSpan::class.java).single()
        assertEquals(0xFF0284C7.toInt(), span.foregroundColor)
        assertEquals("티맵콜", title.subSequence(title.getSpanStart(span), title.getSpanEnd(span)).toString())
    }

    @Test
    fun corporateCallNotificationTitleIsGold() {
        val call = NearbyCall.parseResponse(
            """{"ok":true,"calls":[{"fp":"f-corp","distance_m":680,"call_type":"법인","type":"corp","app":"colma",
               "origin":"대치","destination":"분당","fare":40000,"payment_type":"P"}]}"""
        ).single()
        assertEquals("corp", call.typeId)
        assertEquals("법인", call.callTypeLabel)
        assertEquals("680m 근방 · 콜마너 법인 콜 포착", call.title())
        val title = CallTypeSpans.notificationTitle(call)
        val span = title.getSpans(0, title.length, ForegroundColorSpan::class.java).single()
        assertEquals(0xFFD97706.toInt(), span.foregroundColor)
        assertEquals("법인", title.subSequence(title.getSpanStart(span), title.getSpanEnd(span)).toString())
    }

    /** 서버가 한글 라벨만 줘도(티맵·로지·콜마너 화면 라벨) 내부 id 로 되돌린다. */
    @Test
    fun newAppLabelsAloneRecoverTheirType() {
        val tmap = NearbyCall.parseResponse(
            """{"ok":true,"calls":[{"fp":"a","distance_m":100,"call_type":"티맵콜","app":"tmap",
               "origin":"선릉","destination":"잠실","fare":22000,"payment_type":"P"}]}"""
        ).single()
        assertEquals("tmapcall", tmap.typeId)
        assertEquals("100m 근방 · 티맵 티맵콜 포착", tmap.title())

        val corp = NearbyCall.parseResponse(
            """{"ok":true,"calls":[{"fp":"b","distance_m":100,"call_type":"법인","app":"logi",
               "origin":"선릉","destination":"잠실","fare":40000,"payment_type":"P"}]}"""
        ).single()
        assertEquals("corp", corp.typeId)
        assertEquals("100m 근방 · 로지 법인 콜 포착", corp.title())
    }

    /**
     * 티맵콜·법인은 카카오T 등급 필터(kakaoTypes) 밖에 있어도 알린다 —
     * v1.0.8 부터 기본값은 여섯 등급 전부지만, 설정값이 좁아도 새 등급은 영영 막히면 안 된다.
     */
    @Test
    fun tmapAndCorporateGradesAreNotGatedByTheKakaoGradeFilter() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val before = Prefs.kakaoTypes(ctx)
        try {
            Prefs.setKakaoTypes(ctx, setOf("normal", "rec", "vip"))
            assertTrue(Prefs.wantsCallType(ctx, "tmapcall"))
            assertTrue(Prefs.wantsCallType(ctx, "corp"))
            assertTrue(Prefs.wantsCallType(ctx, "normal"))
            assertFalse(Prefs.wantsCallType(ctx, "partner"))
            assertFalse(Prefs.wantsCallType(ctx, "low"))
        } finally {
            Prefs.setKakaoTypes(ctx, before)
        }
    }

    // ---------------------------------------------------------------- JSON

    @Test
    fun parsesServerResponseIntoNearbyCalls() {
        val json = """
            {"ok":true,"now_ms":1796695755351,"radius_m":1000,"since_ms":0,"count":2,"calls":[
              {"fp":"fp1","distance_m":321,"call_type":"프리미엄","type":"vip","app":"kakao",
               "origin":"역삼","destination":"판교","fare":45000,"payment_type":"P",
               "spot":"yeoksam","ts":1796695754805,"ago_ms":546,"event_type":"vanished"},
              {"fp":"fp2","distance_m":455,"call_type":"귀가지원","type":"home","app":"tmap",
               "origin":"대치","destination":"분당","fare":38000,"payment_type":"현금",
               "spot":"hanti","ts":1796695754905,"ago_ms":446,"event_type":"seen"}
            ]}
        """.trimIndent()
        val calls = NearbyCall.parseResponse(json)
        assertEquals(2, calls.size)

        val first = calls[0]
        assertEquals("fp1", first.fp)
        assertEquals("vip", first.typeId)
        assertEquals("카카오T", first.appLabel)
        assertEquals("320m 근방 · 카카오T 프리미엄 콜 포착", first.title())
        assertEquals("역삼 → 판교", first.route())
        assertTrue(first.detail().endsWith(" · " + NearbyCallFormat.timeText(first.ts)) ||
            first.detail() == "45,000P")
        assertTrue(first.detail(), first.detail().startsWith("45,000P"))
        assertEquals(0xFFF59E0B.toInt(), CallTypeStyle.colorInt(first.typeId))

        val second = calls[1]
        assertEquals("home", second.typeId)
        assertEquals("티맵", second.appLabel)
        assertEquals("460m 근방 · 티맵 귀가지원 콜 포착", second.title())
        assertEquals("대치 → 분당", second.route())
        assertTrue(second.detail(), second.detail().startsWith("38,000원(현금)"))
    }

    @Test
    fun koreanLabelAloneIsEnoughToRecoverType() {
        val json = """{"ok":true,"calls":[{"fp":"x","distance_m":100,"call_type":"추천가",
            "origin":"선릉","destination":"잠실","fare":12000,"payment_type":"P"}]}"""
        val call = NearbyCall.parseResponse(json).single()
        assertEquals("rec", call.typeId)
        assertEquals("100m 근방 · 카카오T 추천가 콜 포착", call.title())
        assertEquals(0xFFEF4444.toInt(), CallTypeStyle.colorInt(call.typeId))
        assertEquals(0xFFDC2626.toInt(), CallTypeStyle.notificationColorInt(call.typeId))
    }

    @Test
    fun brokenOrEmptyResponseYieldsNoCalls() {
        assertTrue(NearbyCall.parseResponse("").isEmpty())
        assertTrue(NearbyCall.parseResponse("not json").isEmpty())
        assertTrue(NearbyCall.parseResponse("""{"ok":false,"reason":"lat_lng_required"}""").isEmpty())
        assertTrue(NearbyCall.parseResponse("""{"ok":true}""").isEmpty())
    }

    @Test
    fun nearbyCallBodyAndTitleAreBuiltFromServerFields() {
        val json = """{"ok":true,"calls":[{"distance_m":0,"type":"low",
            "origin":"한티","destination":"수내","fare":9000,"payment_type":"현금"}]}"""
        val call = NearbyCall.parseResponse(json).single()
        assertNotNull(call.fp)
        assertEquals("0m 근방 · 카카오T 저단가 콜 포착", call.title())
        assertEquals("한티 → 수내", call.route())
        assertTrue(call.detail(), call.detail().startsWith("9,000원(현금)"))
    }

    // ------------------------------------------------- 실제 알림 3줄(BigTextStyle)

    @Test
    fun nearbyNotificationShowsThreeLinesInBigText() {
        val context = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val app = context.applicationContext
        val call = NearbyCall.parseResponse(
            """{"ok":true,"calls":[{"fp":"n1","distance_m":680,"call_type":"프리미엄","type":"vip","app":"kakao",
               "origin":"선릉역 2번출구","destination":"강남역 11번출구","fare":46000,"payment_type":"현금",
               "ts":$ts1234}]}"""
        ).single()

        val before = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"))
            Notifier.showNearby(app, call)
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val posted = shadowOf(nm).allNotifications.single()
            val big = posted.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            assertEquals(
                "선릉역 2번출구 → 강남역 11번출구\n46,000원(현금) · 12:34",
                big
            )
            assertEquals(
                "680m 근방 · 카카오T 프리미엄 콜 포착",
                posted.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            )
            // 접힌 채로도 경로·요금·시각이 한 줄에 남는다.
            assertEquals(
                "선릉역 2번출구 → 강남역 11번출구 · 46,000원(현금) · 12:34",
                posted.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            )
        } finally {
            TimeZone.setDefault(before)
        }
    }

    @Test
    fun nearbyNotificationWithoutTimestampKeepsTwoLines() {
        val context = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val app = context.applicationContext
        val call = NearbyCall.parseResponse(
            """{"ok":true,"calls":[{"fp":"n2","distance_m":140,"call_type":"추천가","type":"rec","app":"colma",
               "origin":"대치동 은마아파트","destination":"삼성역 6번출구","fare":28000,"payment_type":"P"}]}"""
        ).single()
        Notifier.showNearby(app, call)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val posted = shadowOf(nm).allNotifications.single()
        assertEquals(
            "대치동 은마아파트 → 삼성역 6번출구\n28,000원",
            posted.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        )
        assertEquals(
            "140m 근방 · 콜마너 추천가 콜 포착",
            posted.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        )
    }
}
