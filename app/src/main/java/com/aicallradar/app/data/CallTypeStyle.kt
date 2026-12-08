package com.aicallradar.app.data

/**
 * 카카오T 콜 종류별 색·이모지 (사용자가 정한 최종 표).
 *
 * - `colorInt`      : 앱 안(어두운 화면)에서 콜 종류 글자에 쓰는 색
 * - `notificationColorInt` : 시스템 알림창(밝은 배경)에서도 읽히도록 한 단계 진한 색
 *
 * 두 값을 한 곳에 모아 알림·최근 콜 목록이 같은 규칙을 쓰게 한다. ARGB Int 라서 화면 없이 검증된다.
 *
 *  제휴     ⚪  앱 흰색 #FFFFFF · 알림 #64748B
 *  저단가   🔘  #64748B
 *  일반     🟢  앱 #22C55E · 알림 #16A34A
 *  추천가   🔴  앱 #EF4444 · 알림 #DC2626
 *  프리미엄 🟡  앱 #F59E0B · 알림 #D97706
 *  귀가지원 🩵  앱 #06B6D4 · 알림 #0891B2
 */
object CallTypeStyle {

    // 앱 안(어두운 UI)
    const val PARTNER_IN_APP = 0xFFFFFFFF.toInt()   // 제휴 — 흰색
    const val LOW_IN_APP = 0xFF64748B.toInt()       // 저단가 — 회색
    const val NORMAL_IN_APP = 0xFF22C55E.toInt()    // 일반 — 초록
    const val REC_IN_APP = 0xFFEF4444.toInt()       // 추천가 — 빨강
    const val VIP_IN_APP = 0xFFF59E0B.toInt()       // 프리미엄 — 금색
    const val HOME_IN_APP = 0xFF06B6D4.toInt()      // 귀가지원 — 청록

    // 시스템 알림(밝은 배경에서도 읽히는 진한 색)
    const val PARTNER_NOTI = 0xFF64748B.toInt()
    const val LOW_NOTI = 0xFF64748B.toInt()
    const val NORMAL_NOTI = 0xFF16A34A.toInt()
    const val REC_NOTI = 0xFFDC2626.toInt()
    const val VIP_NOTI = 0xFFD97706.toInt()
    const val HOME_NOTI = 0xFF0891B2.toInt()

    /** 콜 종류 id(partner/low/normal/rec/vip/home) → 앱 안 강조 색. */
    fun colorInt(typeId: String?): Int = when (CallType.fromId(typeId)) {
        CallType.PARTNER -> PARTNER_IN_APP
        CallType.LOW -> LOW_IN_APP
        CallType.NORMAL -> NORMAL_IN_APP
        CallType.REC -> REC_IN_APP
        CallType.VIP -> VIP_IN_APP
        CallType.HOME -> HOME_IN_APP
    }

    /** 콜 종류 id → 시스템 알림 글자 색. */
    fun notificationColorInt(typeId: String?): Int = when (CallType.fromId(typeId)) {
        CallType.PARTNER -> PARTNER_NOTI
        CallType.LOW -> LOW_NOTI
        CallType.NORMAL -> NORMAL_NOTI
        CallType.REC -> REC_NOTI
        CallType.VIP -> VIP_NOTI
        CallType.HOME -> HOME_NOTI
    }

    /** 콜 종류 id → 제목 앞 점 이모지. */
    fun emoji(typeId: String?): String = when (CallType.fromId(typeId)) {
        CallType.PARTNER -> "⚪"
        CallType.LOW -> "🔘"
        CallType.NORMAL -> "🟢"
        CallType.REC -> "🔴"
        CallType.VIP -> "🟡"
        CallType.HOME -> "🩵"
    }

    /** 서버가 한글 라벨만 줬을 때 id 로 되돌린다. */
    fun idForLabel(label: String): String = when (label.trim()) {
        "프리미엄", "VIP", "vip" -> CallType.VIP.id
        "귀가지원" -> CallType.HOME.id
        "추천가" -> CallType.REC.id
        "저단가" -> CallType.LOW.id
        "제휴", "제휴(070)" -> CallType.PARTNER.id
        "일반" -> CallType.NORMAL.id
        else -> CallType.NORMAL.id
    }
}
