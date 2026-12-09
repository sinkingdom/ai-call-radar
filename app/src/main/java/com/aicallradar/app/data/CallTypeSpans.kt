package com.aicallradar.app.data

import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan

/**
 * 콜 종류 글자만 색을 입힌 SpannableString 을 만든다 — 알림 제목과 앱 안 최근 콜 목록이 같이 쓴다.
 *
 * 점 이모지(⚪🔘🟢🔴🟡🩵)는 쓰지 않는다. 프리미엄·법인(금), 일반(초록), 추천가(빨강),
 * 귀가지원(청록), 티맵콜(하늘) 등급만 색이 있고, 카카오T의 제휴·저단가는 색 없이 기본 글자색 그대로 나간다.
 */
object CallTypeSpans {

    /** [text] 안에서 [label] 부분만 [color] 로 칠한다. label/색이 없으면 그대로 둔다. */
    fun colorLabel(text: String, label: String, color: Int?): SpannableString {
        val sp = SpannableString(text)
        if (color == null || label.isEmpty()) return sp
        val start = text.indexOf(label)
        if (start < 0) return sp
        sp.setSpan(
            ForegroundColorSpan(color),
            start,
            start + label.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        return sp
    }

    /** 알림 제목: `320m 근방 · 프리미엄 콜 포착` 에서 '프리미엄' 만 알림용 색으로. */
    fun notificationTitle(call: NearbyCall): SpannableString =
        colorLabel(call.title(), call.callTypeLabel, CallTypeStyle.notificationColorInt(call.typeId))

    /** 앱 안 최근 콜 목록: `프리미엄` 만 앱 색으로. 색 없는 등급은 글자 그대로. */
    fun inAppLabel(typeId: String, label: String): SpannableString =
        colorLabel(label, label, CallTypeStyle.colorInt(typeId))
}
