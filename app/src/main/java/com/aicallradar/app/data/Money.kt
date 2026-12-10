package com.aicallradar.app.data

import java.text.NumberFormat
import java.util.Locale

/**
 * 금액 표기 — 기사 앱마다 돈이 쌓이는 단위가 다르다.
 *
 *  - 카카오T · 티맵 : 포인트(P)로 들어오는 구조라 `9,000P`
 *  - 콜마너 · 로지 : 원 단위 정산이라 `12,000원`
 *  - 현금콜        : 실제로 받는 돈이라 `9,000원` (수수료 20%를 뺀 실수령 기준)
 *
 * 하루 합계(총 요금·순수익·시간당)는 단위가 섞이므로 항상 원으로 합산해 보여 준다.
 */
object Money {

    /** 그 앱의 기본 금액 단위. 모르는 앱은 원. */
    fun unit(app: String?): String = when (CallApp.fromId(app)) {
        CallApp.KAKAO, CallApp.TMAP -> "P"
        else -> "원"
    }

    /** `9,000P` · `12,000원` · 현금이면 `9,000원`. */
    fun text(app: String?, value: Int, cash: Boolean = false): String {
        val n = NumberFormat.getNumberInstance(Locale.KOREA).format(value)
        return n + if (cash) "원" else unit(app)
    }

    /** 현금이라는 것까지 글자로 밝혀야 할 때: `38,000원(현금)` */
    fun cashText(value: Int): String =
        NumberFormat.getNumberInstance(Locale.KOREA).format(value) + "원(현금)"
}
