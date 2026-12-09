package com.aicallradar.app

import android.content.Context

/**
 * 시작 전 권한 안내(온보딩) — 네 가지 필수 권한의 순서·이유·설정 경로를 한 곳에서 만든다.
 *
 * 화면([MainActivity])은 이 목록을 그대로 그리고, 실제 허용 여부는 [AppPermissions] 가 판정한다.
 * 순서는 사용자가 폰에서 만나는 순서 그대로다 — 위치 → 알림 → 접근성 → 다른 앱 위에 표시.
 */
object PermissionOnboarding {

    enum class Key(val id: String) {
        LOCATION("location"),
        NOTIFICATION("notification"),
        ACCESSIBILITY("accessibility"),
        OVERLAY("overlay")
    }

    /**
     * @param number 화면에 보이는 단계 번호(1~4)
     * @param title 단계 이름
     * @param reason 왜 필요한지 한 줄
     * @param howTo 설정에서 어디로 들어가 무엇을 누르는지
     * @param note 접근성처럼 막힐 때의 보조 안내(없으면 null)
     * @param button 그 권한을 바로 열거나 요청하는 버튼 글자
     */
    data class Step(
        val key: Key,
        val number: Int,
        val title: String,
        val reason: String,
        val howTo: List<String>,
        val note: String?,
        val button: String
    )

    const val DIALOG_TITLE = "콜레이더 시작 전 권한 허용"
    const val RADAR_LOCK_TITLE = "위치·알림·접근성 권한을 켜야 500m 레이더가 작동합니다"
    const val DONE_TOAST = "권한 설정 완료 · 500m 레이더를 시작합니다"
    const val LATER = "나중에"

    /** 표시 순서 고정 — 위치 → 알림 → 접근성 → 다른 앱 위에 표시. */
    val steps: List<Step> = listOf(
        Step(
            Key.LOCATION, 1, "위치 권한",
            "내 주변 500m 콜과 빈 구역을 지도에 그리려면 필요합니다.",
            listOf("버튼을 누르고 뜨는 팝업에서 \"앱 사용 중에만 허용\" 선택"),
            null, "위치 허용하기"
        ),
        Step(
            Key.NOTIFICATION, 2, "알림 권한",
            "콜이 뜨는 순간을 놓치지 않게 알려 드립니다.",
            listOf("버튼을 누르고 뜨는 팝업에서 \"허용\" 선택"),
            null, "알림 허용하기"
        ),
        Step(
            Key.ACCESSIBILITY, 3, "접근성 (콜 정보 읽기)",
            "대리 기사 앱 화면의 콜 정보를 읽기 위해 필요합니다. 자동 수락·클릭은 하지 않습니다.",
            listOf("설치된 앱 → AI 콜레이더 → \"사용 중\" 켜기"),
            "만약 회색으로 안 눌리면: 휴대폰 설정 → 애플리케이션 → AI 콜레이더 → 오른쪽 위 ⋮ " +
                "→ \"제한된 설정 허용\" 후 다시 켜기 (화면의 콜 정보만 읽으며 자동 수락·클릭은 하지 않습니다)",
            "접근성 켜기"
        ),
        Step(
            Key.OVERLAY, 4, "다른 앱 위에 표시",
            "기사 앱 화면 위에 얇은 레이더 바를 띄우려면 필요합니다.",
            listOf("목록에서 AI 콜레이더를 찾아 \"허용\" 켜기"),
            null, "다른 앱 위에 표시 켜기"
        )
    )

    /** 지금 이 폰의 네 권한 상태. */
    fun granted(c: Context): Map<Key, Boolean> = mapOf(
        Key.LOCATION to AppPermissions.location(c),
        Key.NOTIFICATION to AppPermissions.notification(c),
        Key.ACCESSIBILITY to AppPermissions.accessibility(c),
        Key.OVERLAY to AppPermissions.overlay(c)
    )

    fun allGranted(granted: Map<Key, Boolean>): Boolean = steps.all { granted[it.key] == true }

    /** 화면에 쓰는 상태 글자 — ✅ 허용됨 / ⚪ 필요 */
    fun statusLabel(on: Boolean): String = if (on) "✅ 허용됨" else "⚪ 필요"

    /** 지금 켜야 할 첫 단계. 다 켜졌으면 null. */
    fun current(granted: Map<Key, Boolean>): Step? = steps.firstOrNull { granted[it.key] != true }

    /** 몇 개 켜졌나 — "2/4" 표시용. */
    fun completedCount(granted: Map<Key, Boolean>): Int = steps.count { granted[it.key] == true }

    fun progressLabel(granted: Map<Key, Boolean>): String =
        completedCount(granted).toString() + "/" + steps.size

    /** 온보딩 가림막 아래에 늘 붙는 안내 — 잠겨도 앱 전체가 먹통은 아니라는 설명. */
    const val LOCK_FOOTER = "권한을 켜고 이 화면으로 돌아오면 레이더가 바로 시작됩니다.\n" +
        "⚙️ 설정(약관·이용권)과 운행일지 탭은 지금도 쓸 수 있습니다."
}
