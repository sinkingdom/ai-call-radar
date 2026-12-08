package com.aicallradar.app

import android.text.style.ForegroundColorSpan
import com.aicallradar.app.data.CallTypeSpans
import com.aicallradar.app.data.CallTypeStyle
import com.aicallradar.app.data.NearbyCall
import com.aicallradar.app.data.NearbyCallFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 근처 콜 알림 문구·색(Spannable)·JSON 해석 검증.
 * 단위 테스트에 org.json 실제 구현이 필요해 Robolectric 으로 돌린다.
 *
 * 2026-12-08 사용자 요청: 제목·목록 앞의 점 이모지(⚪🔘🟢🔴🟡🩵)는 쓰지 않고,
 * 프리미엄(금)·일반(초록)·추천가(빨강)·귀가지원(청록) 네 등급 글자에만 색을 입힌다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NearbyCallTest {

    // ---------------------------------------------------------------- 문구

    @Test
    fun premiumTitleHasNoEmojiAndKeepsDistance() {
        assertEquals(
            "320m 근방 · 프리미엄 콜 포착",
            NearbyCallFormat.title(320, "vip", "프리미엄")
        )
    }

    @Test
    fun homeCareTitleHasNoEmoji() {
        assertEquals(
            "320m 근방 · 귀가지원 콜 포착",
            NearbyCallFormat.title(320, "home", "귀가지원")
        )
    }

    @Test
    fun everyCallTypeHasItsOwnWordingWithoutEmoji() {
        val expected = mapOf(
            "partner" to "320m 근방 · 제휴 콜 포착",
            "low" to "320m 근방 · 저단가 콜 포착",
            "normal" to "320m 근방 · 일반 콜 포착",
            "rec" to "320m 근방 · 추천가 콜 포착",
            "vip" to "320m 근방 · 프리미엄 콜 포착",
            "home" to "320m 근방 · 귀가지원 콜 포착"
        )
        for ((type, text) in expected) {
            assertEquals(type, text, NearbyCallFormat.title(320, type, ""))
        }
    }

    @Test
    fun noTitleStartsWithALeadingEmoji() {
        val emojis = listOf("🟡", "🩵", "🔴", "🟢", "🔘", "⚪")
        for (type in listOf("partner", "low", "normal", "rec", "vip", "home")) {
            val title = NearbyCallFormat.title(320, type, "")
            assertTrue(type, title.startsWith("320m"))
            for (e in emojis) assertTrue(type, !title.contains(e))
        }
    }

    @Test
    fun titleFallsBackToKoreanLabelWhenTypeIdIsMissing() {
        assertEquals(
            "480m 근방 · 추천가 콜 포착",
            NearbyCallFormat.title(482, "", "추천가")
        )
    }

    @Test
    fun distanceIsRoundedToTenMeters() {
        assertEquals(320, NearbyCallFormat.roundedDistanceMeters(321))
        assertEquals(460, NearbyCallFormat.roundedDistanceMeters(455))
        assertEquals(40, NearbyCallFormat.roundedDistanceMeters(40))
        assertEquals(0, NearbyCallFormat.roundedDistanceMeters(-5))
    }

    @Test
    fun bodyShowsRouteAndPrepaidFare() {
        assertEquals(
            "역삼 → 판교 · 45,000P",
            NearbyCallFormat.body("역삼", "판교", 45000, "P")
        )
    }

    @Test
    fun bodyShowsCashFareWithWon() {
        assertEquals(
            "대치 → 분당 · 38,000원(현금)",
            NearbyCallFormat.body("대치", "분당", 38000, "현금")
        )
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
    fun highlightedTypesAreExactlyTheFourRequestedOnes() {
        val highlighted = listOf("partner", "low", "normal", "rec", "vip", "home")
            .filter { CallTypeStyle.isHighlighted(it) }
        assertEquals(listOf("normal", "rec", "vip", "home"), highlighted)
    }

    // ------------------------------------------------------- Spannable 색

    @Test
    fun notificationTitleColorsOnlyTheCallTypeText() {
        val call = NearbyCall.parseResponse(
            """{"ok":true,"calls":[{"fp":"f1","distance_m":320,"call_type":"프리미엄","type":"vip",
               "origin":"역삼","destination":"판교","fare":45000,"payment_type":"P"}]}"""
        ).single()

        val title = CallTypeSpans.notificationTitle(call)
        assertEquals("320m 근방 · 프리미엄 콜 포착", title.toString())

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
            """{"ok":true,"calls":[{"fp":"f2","distance_m":320,"call_type":"귀가지원","type":"home",
               "origin":"대치","destination":"분당","fare":38000,"payment_type":"현금"}]}"""
        ).single()
        val title = CallTypeSpans.notificationTitle(call)
        assertEquals("320m 근방 · 귀가지원 콜 포착", title.toString())
        val span = title.getSpans(0, title.length, ForegroundColorSpan::class.java).single()
        assertEquals(0xFF0891B2.toInt(), span.foregroundColor)
        assertEquals("귀가지원", title.subSequence(title.getSpanStart(span), title.getSpanEnd(span)).toString())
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
            """{"ok":true,"calls":[{"fp":"f3","distance_m":320,"call_type":"제휴","type":"partner",
               "origin":"역삼","destination":"판교","fare":45000,"payment_type":"P"}]}"""
        ).single()
        val title = CallTypeSpans.notificationTitle(call)
        assertEquals("320m 근방 · 제휴 콜 포착", title.toString())
        assertEquals(0, title.getSpans(0, title.length, ForegroundColorSpan::class.java).size)
    }

    @Test
    fun colorLabelLeavesTextUntouchedWhenLabelMissing() {
        val sp = CallTypeSpans.colorLabel("320m 근방", "프리미엄", 0xFF000000.toInt())
        assertEquals("320m 근방", sp.toString())
        assertEquals(0, sp.getSpans(0, sp.length, ForegroundColorSpan::class.java).size)
    }

    // ---------------------------------------------------------------- JSON

    @Test
    fun parsesServerResponseIntoNearbyCalls() {
        val json = """
            {"ok":true,"now_ms":1796695755351,"radius_m":1000,"since_ms":0,"count":2,"calls":[
              {"fp":"fp1","distance_m":321,"call_type":"프리미엄","type":"vip","app":"kakao",
               "origin":"역삼","destination":"판교","fare":45000,"payment_type":"P",
               "spot":"yeoksam","ts":1796695754805,"ago_ms":546,"event_type":"vanished"},
              {"fp":"fp2","distance_m":455,"call_type":"귀가지원","type":"home","app":"kakao",
               "origin":"대치","destination":"분당","fare":38000,"payment_type":"현금",
               "spot":"hanti","ts":1796695754905,"ago_ms":446,"event_type":"seen"}
            ]}
        """.trimIndent()
        val calls = NearbyCall.parseResponse(json)
        assertEquals(2, calls.size)

        val first = calls[0]
        assertEquals("fp1", first.fp)
        assertEquals("vip", first.typeId)
        assertEquals("320m 근방 · 프리미엄 콜 포착", first.title())
        assertEquals("역삼 → 판교 · 45,000P", first.body())
        assertEquals(0xFFF59E0B.toInt(), CallTypeStyle.colorInt(first.typeId))

        val second = calls[1]
        assertEquals("home", second.typeId)
        assertEquals("460m 근방 · 귀가지원 콜 포착", second.title())
        assertEquals("대치 → 분당 · 38,000원(현금)", second.body())
    }

    @Test
    fun koreanLabelAloneIsEnoughToRecoverType() {
        val json = """{"ok":true,"calls":[{"fp":"x","distance_m":100,"call_type":"추천가",
            "origin":"선릉","destination":"잠실","fare":12000,"payment_type":"P"}]}"""
        val call = NearbyCall.parseResponse(json).single()
        assertEquals("rec", call.typeId)
        assertEquals("100m 근방 · 추천가 콜 포착", call.title())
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
        assertEquals("0m 근방 · 저단가 콜 포착", call.title())
        assertEquals("한티 → 수내 · 9,000원(현금)", call.body())
    }
}
