package com.aicallradar.app.data

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID

/** 앱 설정 저장소. 모든 값은 기기 안에만 저장된다. */
object Prefs {
    const val DEFAULT_SERVER = "http://175.45.201.150:8082"

    /** 감시할 기사 앱 패키지 — 판올림에 따라 이름이 늘어나는 계열도 있다(아래 CallApp.ofPackage 가 보충한다). */
    const val DEFAULT_PACKAGES =
        "com.kakao.taxi.driver,com.tmapmobility.drive.driver,com.logisoft.Logi4,com.logisoft.Logi5," +
            "com.callmanerdriver2sharp1,com.callmanerdriver2sharp2,com.callmanerdriver2sharp3"

    val DEFAULT_APPS: Set<String> = setOf("kakao", "tmap", "colma", "logi")
    val DEFAULT_KAKAO_TYPES: Set<String> = setOf("normal", "rec", "vip")

    private const val NAME = "aicall_prefs"

    private fun sp(c: Context): SharedPreferences =
        c.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun ensureDeviceId(c: Context): String {
        val s = sp(c)
        val existing = s.getString("device_id", null)
        if (!existing.isNullOrBlank()) return existing
        // 지인 코드 1회용(1대 기기) 확인용. 안드로이드 ID(앱 서명키 단위로 고정)를 그대로 쓴다.
        val androidId = try {
            android.provider.Settings.Secure.getString(
                c.contentResolver,
                android.provider.Settings.Secure.ANDROID_ID
            )
        } catch (e: Exception) {
            null
        }
        val id = if (!androidId.isNullOrBlank() && androidId != "9774d56d682e549c") {
            androidId
        } else {
            "dev-" + UUID.randomUUID().toString().replace("-", "").take(12)
        }
        s.edit().putString("device_id", id).apply()
        return id
    }

    fun serverUrl(c: Context): String = sp(c).getString("server_url", DEFAULT_SERVER) ?: DEFAULT_SERVER

    fun setServerUrl(c: Context, value: String) {
        sp(c).edit().putString("server_url", value).apply()
    }

    fun enabledApps(c: Context): Set<String> =
        sp(c).getStringSet("enabled_apps", null) ?: DEFAULT_APPS

    fun setEnabledApps(c: Context, value: Set<String>) {
        sp(c).edit().putStringSet("enabled_apps", HashSet(value)).apply()
    }

    fun kakaoTypes(c: Context): Set<String> =
        sp(c).getStringSet("kakao_types", null) ?: DEFAULT_KAKAO_TYPES

    fun setKakaoTypes(c: Context, value: Set<String>) {
        sp(c).edit().putStringSet("kakao_types", HashSet(value)).apply()
    }

    /**
     * 이 콜 등급을 알림으로 띄울지.
     *
     * 설정의 '받을 콜 등급'(kakaoTypes)은 카카오T 여섯 등급에만 적용된다. 티맵콜·법인처럼
     * 다른 앱에서만 나오는 등급은 그 필터에 없어도 항상 알린다 — 이 앱을 쓰는 목적이 그것이다.
     */
    fun wantsCallType(c: Context, typeId: String): Boolean {
        if (!CallType.KAKAO_GRADES.contains(typeId)) return true
        return kakaoTypes(c).contains(typeId)
    }

    fun floatEnabled(c: Context): Boolean = sp(c).getBoolean("float_enabled", false)

    fun setFloatEnabled(c: Context, value: Boolean) {
        sp(c).edit().putBoolean("float_enabled", value).apply()
    }

    fun pushEnabled(c: Context): Boolean = sp(c).getBoolean("push_enabled", true)

    fun proTier(c: Context): Boolean = sp(c).getBoolean("pro_tier", true)

    fun rankThreshold(c: Context): Int = sp(c).getInt("rank_threshold", 3)

    fun distLimitMeters(c: Context): Int {
        val raw = sp(c).getString("dist_limit", "500") ?: "500"
        return raw.toIntOrNull() ?: 500
    }

    fun packagesRaw(c: Context): String =
        sp(c).getString("packages", DEFAULT_PACKAGES) ?: DEFAULT_PACKAGES

    fun setPackagesRaw(c: Context, value: String) {
        sp(c).edit().putString("packages", value).apply()
    }

    fun packages(c: Context): Set<String> =
        packagesRaw(c)
            .split(',', ';', '\n', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

    // ------------------------------------------------------------ 운행일지

    /** 건당 보험료(원). 기본 0원 — 쓰는 사람만 넣는다. */
    fun insurancePerRide(c: Context): Int = sp(c).getInt("log_insurance", 0)

    fun setInsurancePerRide(c: Context, value: Int) {
        sp(c).edit().putInt("log_insurance", value.coerceIn(0, 100000)).apply()
    }

    /** 배정 완료 화면을 운행일지에 자동 기록할지. */
    fun logbookEnabled(c: Context): Boolean = sp(c).getBoolean("logbook_enabled", true)

    fun setLogbookEnabled(c: Context, value: Boolean) {
        sp(c).edit().putBoolean("logbook_enabled", value).apply()
    }
}
