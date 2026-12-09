package com.aicallradar.app.data

/**
 * 콜 등급별 글자색 (사용자가 정한 최종 표).
 *
 * 색은 **강조 등급에만** 입힌다. 카카오T의 제휴·저단가는 기본 글자색 그대로 두고, 앞에 붙이던 점
 * 이모지(⚪🔘🟢🔴🟡🩵)는 알림 제목·최근 콜 목록 어디에도 쓰지 않는다.
 *
 * - `colorInt`               : 앱 안(어두운 화면)에서 콜 종류 글자에 쓰는 색
 * - `notificationColorInt`   : 시스템 알림창(밝은 배경)에서도 읽히도록 한 단계 진한 색
 *
 *  프리미엄  앱 #F59E0B · 알림 #D97706  (금색)
 *  법인      앱 #F59E0B · 알림 #D97706  (금색 — 프리미엄과 같은 강조색)
 *  일반      앱 #22C55E · 알림 #16A34A  (초록)
 *  추천가    앱 #EF4444 · 알림 #DC2626  (빨강)
 *  귀가지원  앱 #06B6D4 · 알림 #0891B2  (청록)
 *  티맵콜    앱 #38BDF8 · 알림 #0284C7  (포인트 하늘색)
 *  제휴      색 없음
 *  저단가    색 없음
 */
object CallTypeStyle {

    // 앱 안(어두운 UI)
    const val NORMAL_IN_APP = 0xFF22C55E.toInt()    // 일반 — 초록
    const val REC_IN_APP = 0xFFEF4444.toInt()       // 추천가 — 빨강
    const val VIP_IN_APP = 0xFFF59E0B.toInt()       // 프리미엄 — 금색
    const val HOME_IN_APP = 0xFF06B6D4.toInt()      // 귀가지원 — 청록
    const val TMAPCALL_IN_APP = 0xFF38BDF8.toInt()  // 티맵콜 — 포인트 하늘색
    const val CORP_IN_APP = 0xFFF59E0B.toInt()      // 법인 — 금색(프리미엄과 같은 강조색)

    // 시스템 알림(밝은 배경에서도 읽히는 진한 색)
    const val NORMAL_NOTI = 0xFF16A34A.toInt()
    const val REC_NOTI = 0xFFDC2626.toInt()
    const val VIP_NOTI = 0xFFD97706.toInt()
    const val HOME_NOTI = 0xFF0891B2.toInt()
    const val TMAPCALL_NOTI = 0xFF0284C7.toInt()
    const val CORP_NOTI = 0xFFD97706.toInt()

    /** 콜 종류 id → 앱 안 강조 색. 카카오T 제휴·저단가는 null(기본 글자색). */
    fun colorInt(typeId: String?): Int? = when (CallType.fromId(typeId)) {
        CallType.PARTNER -> null
        CallType.LOW -> null
        CallType.NORMAL -> NORMAL_IN_APP
        CallType.REC -> REC_IN_APP
        CallType.VIP -> VIP_IN_APP
        CallType.HOME -> HOME_IN_APP
        CallType.TMAPCALL -> TMAPCALL_IN_APP
        CallType.CORP -> CORP_IN_APP
    }

    /** 콜 종류 id → 시스템 알림 글자 색. 카카오T 제휴·저단가는 null(기본 글자색). */
    fun notificationColorInt(typeId: String?): Int? = when (CallType.fromId(typeId)) {
        CallType.PARTNER -> null
        CallType.LOW -> null
        CallType.NORMAL -> NORMAL_NOTI
        CallType.REC -> REC_NOTI
        CallType.VIP -> VIP_NOTI
        CallType.HOME -> HOME_NOTI
        CallType.TMAPCALL -> TMAPCALL_NOTI
        CallType.CORP -> CORP_NOTI
    }

    /** 색을 입히는 등급인지 — 화면에서 '기본색'과 '강조색'을 구분할 때 쓴다. */
    fun isHighlighted(typeId: String?): Boolean = colorInt(typeId) != null

    /** 서버가 한글 라벨만 줬을 때 id 로 되돌린다. */
    fun idForLabel(label: String): String = when (label.trim()) {
        "프리미엄", "VIP", "vip" -> CallType.VIP.id
        "귀가지원" -> CallType.HOME.id
        "추천가" -> CallType.REC.id
        "저단가" -> CallType.LOW.id
        "제휴", "제휴(070)" -> CallType.PARTNER.id
        "티맵콜" -> CallType.TMAPCALL.id
        "법인", "법인콜" -> CallType.CORP.id
        "일반" -> CallType.NORMAL.id
        else -> CallType.NORMAL.id
    }
}
