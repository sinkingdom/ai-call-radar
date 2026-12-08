package com.aicallradar.app.data

import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan

/**
 * 콜 종류 글자만 색을 입힌 SpannableString 을 만든다 — 알림 제목과 앱 안 최근 콜 목록이 같이 쓴다.
 * (이모지·거리·경로는 기본 글자색 그대로 두고 종류 이름만 칠한다.)
 */
object CallTypeSpans {

    /** [text] 안에서 [label] 부분만 [color] 로 칠한다. label 이 없으면 색 없이 그대로. */
    fun colorLabel(text: String, label: String, color: Int): SpannableString {
        val sp = SpannableString(text)
        if (label.isEmpty()) return sp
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

    /** 알림 제목: `🟡 320m 근방 · 프리미엄 콜 포착` 에서 '프리미엄' 만 알림용 색으로. */
    fun notificationTitle(call: NearbyCall): SpannableString =
        colorLabel(call.title(), call.callTypeLabel, CallTypeStyle.notificationColorInt(call.typeId))

    /** 앱 안 최근 콜 목록: `🟡 프리미엄` 에서 '프리미엄' 만 앱 색으로. */
    fun inAppLabel(typeId: String, label: String): SpannableString =
        colorLabel(
            CallTypeStyle.emoji(typeId) + " " + label,
            label,
            CallTypeStyle.colorInt(typeId)
        )
}
