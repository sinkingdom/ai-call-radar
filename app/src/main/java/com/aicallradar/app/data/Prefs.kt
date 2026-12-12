package com.aicallradar.app.data

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID

/** 앱 설정 저장소. 모든 값은 기기 안에만 저장된다. */
object Prefs {
    const val DEFAULT_SERVER = "http://175.45.201.150:8082"

    /**
     * 감시할 기사 앱 패키지 — **접근성 서비스가 OS 차원에서 받아 주는 목록과 같아야 한다**(v1.0.34).
     *
     * `res/xml/accessibility_service_config.xml` 의 `android:packageNames` 가 이 목록으로 잠겨 있어,
     * 여기 없는 앱의 접근성 이벤트는 안드로이드가 서비스에 아예 전달하지 않는다. 두 목록이 어긋나면
     * (한쪽에만 있는 패키지) 그 앱의 콜이 조용히 안 잡히므로, `AccessibilityPackageLockTest` 가
     * 두 목록이 같은지·모든 이름이 [CallApp] 으로 판정되는지 검사한다.
     *
     * 2026-12-12 플레이 스토어에서 기사용 앱 4종의 실제 패키지를 하나씩 확인해 확정했다:
     *  - 카카오T 대리 기사용 `com.kakao.wheel.driver`
     *  - 티맵 대리 기사님 `com.tmapmobility.drive.driver` (3.8.3)
     *  - 로지 `com.logisoft.Logi4`(로지D1) · `com.logisoft.Logi5`(로지D2) · `com.logisoft.SmartDual1`(로지분할)
     *  - 콜마너 `com.callmanerdriver2sharp1`(콜마너) · `2`(콜마너2) · `3`(콜마너3) · `4`(콜마너4)
     *
     * `com.kakao.taxi.driver` 는 **카카오 T 택시 기사용**이라서 뺐다 — 대리 콜이 아니라 택시 콜이
     * 들어와 운행일지를 오염시킨다(v1.0.33까지는 감시 목록에 있었다).
     * 통합 앱 카카오 T 픽커(`com.kakaomobility.flexer`)는 퀵·배송 콜이 섞여 오므로 넣지 않는다(2026-12-10 사용자 지정).
     */
    const val DEFAULT_PACKAGES =
        "com.kakao.wheel.driver," +
            "com.tmapmobility.drive.driver,com.logisoft.Logi4,com.logisoft.Logi5,com.logisoft.SmartDual1," +
            "com.callmanerdriver2sharp1,com.callmanerdriver2sharp2,com.callmanerdriver2sharp3," +
            "com.callmanerdriver2sharp4"

    val DEFAULT_APPS: Set<String> = setOf("kakao", "tmap", "colma", "logi")
    /**
     * 기본으로 받을 카카오T 등급 — **제휴(070)는 기본으로 받지 않는다**(v1.0.19).
     *
     * 사용자 지시(2026-12-10): "제휴콜은 안 들어오게 해줘."
     * 나머지 다섯 등급(귀가지원·프리미엄·추천가·일반·저단가)은 그대로 받는다.
     * v1.0.8~v1.0.18 은 여섯 등급을 모두 받았으므로, 그 판에서 저장된 선택은 아래
     * [KEY_PARTNER_OFF_ONCE] 로 최초 1번만 제휴를 걷어 낸다.
     */
    val DEFAULT_KAKAO_TYPES: Set<String> =
        setOf("low", "normal", "rec", "vip", "home")

    /** v1.0.19 한 번짜리 이전 표시 — 예전 판이 저장해 둔 `partner` 를 최초 1번만 뺀다. */
    private const val KEY_PARTNER_OFF_ONCE = "migrated_partner_off_v19"

    /** 탐색 반경 — 지도 원 크기·근방 콜 조회에 함께 쓰는 두 값(기본 500m). */
    val RADII: List<Int> = listOf(500, 1000)
    const val DEFAULT_RADIUS_M = 500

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

    /** 이 기사 앱을 감시하는가 — 꺼 두면 그 앱의 콜은 읽지도, 알리지도 않는다. */
    fun isAppEnabled(c: Context, appId: String): Boolean = enabledApps(c).contains(appId)

    /**
     * 감시 앱 켜기/끄기. 마지막 한 개는 끄지 않는다 — 다 끄면 알림이 하나도 오지 않아
     * 고장으로 보이기 때문이다. 실제로 바뀌었으면 true.
     */
    fun setAppEnabled(c: Context, appId: String, on: Boolean): Boolean {
        val current = HashSet(enabledApps(c))
        if (on) {
            if (!current.add(appId)) return false
        } else {
            if (current.size <= 1 || !current.contains(appId)) return false
            current.remove(appId)
        }
        setEnabledApps(c, current)
        return true
    }

    /** 설정 화면에 늘어놓을 순서(카카오T · 티맵 · 콜마너 · 로지). */
    fun enabledAppIds(): List<String> = CallApp.values().map { it.id }

    /**
     * 받을 카카오T 등급.
     *
     * v1.0.19 부터는 저장된 값이 있더라도 **한 번만** `제휴(070)` 를 걷어 낸다 —
     * v1.0.8~v1.0.18 이 여섯 등급을 저장해 둔 기기가 업데이트하자마자 제휴를 안 받게 하기 위해서다.
     * 그 뒤에 [setKakaoTypes] 로 다시 고른 값은 그대로 존중한다(이전은 다시 하지 않는다).
     */
    fun kakaoTypes(c: Context): Set<String> {
        val s = sp(c)
        val stored = s.getStringSet("kakao_types", null)
        if (!s.getBoolean(KEY_PARTNER_OFF_ONCE, false)) {
            val out = HashSet(stored ?: DEFAULT_KAKAO_TYPES)
            out.remove(CallType.PARTNER.id)
            s.edit()
                .putStringSet("kakao_types", out)
                .putBoolean(KEY_PARTNER_OFF_ONCE, true)
                .apply()
            return out
        }
        return stored ?: DEFAULT_KAKAO_TYPES
    }

    fun setKakaoTypes(c: Context, value: Set<String>) {
        sp(c).edit()
            .putStringSet("kakao_types", HashSet(value))
            // 사용자가 직접 고른 값은 이전 대상이 아니다.
            .putBoolean(KEY_PARTNER_OFF_ONCE, true)
            .apply()
    }

    /**
     * 이 콜 등급을 받을지(기록·전송·알림).
     *
     * 설정의 '받을 콜 등급'(kakaoTypes)은 카카오T 여섯 등급에만 적용된다. 끈 등급은
     * 수신 콜 목록에 쌓지도, 서버로 보내지도, 알리지도 않는다(v1.0.19 — 기본으로 끈 제휴가 그렇다).
     * 티맵콜·법인처럼 다른 앱에서만 나오는 등급은 그 필터에 없어도 항상 받는다 — 이 앱을 쓰는 목적이 그것이다.
     */
    fun wantsCallType(c: Context, typeId: String): Boolean {
        if (!CallType.KAKAO_GRADES.contains(typeId)) return true
        return kakaoTypes(c).contains(typeId)
    }

    /**
     * 마지막으로 찾아 둔 동네 이름 — 플로팅 바가 지오코딩을 아직 못 받았을 때
     * `현위치` 대신 보여 준다(기기를 껐다 켜도 남는다).
     */
    fun lastDong(c: Context): String? = sp(c).getString("last_dong", null)

    fun setLastDong(c: Context, value: String?) {
        val v = value?.trim().orEmpty()
        if (v.isEmpty()) sp(c).edit().remove("last_dong").apply()
        else sp(c).edit().putString("last_dong", v).apply()
    }

    fun floatEnabled(c: Context): Boolean = sp(c).getBoolean("float_enabled", false)

    fun setFloatEnabled(c: Context, value: Boolean) {
        sp(c).edit().putBoolean("float_enabled", value).apply()
    }

    fun pushEnabled(c: Context): Boolean = sp(c).getBoolean("push_enabled", true)

    /**
     * 상단 콜 알림(근처 콜 포착·내 콜 포착 팝업)을 띄울지. 기본 켜짐 (v1.0.20).
     *
     * 끄면 헤드업 팝업만 안 뜨고, 레이더·수신 콜 수집·운행일지·복귀 교통편 알림은 그대로 돈다.
     * 사용자 요청: "콜이 몰리는 시간에 상단 알림이 화면 위로 떨어져 콜 잡는 데 방해가 된다."
     */
    fun callAlertsEnabled(c: Context): Boolean = sp(c).getBoolean(KEY_CALL_ALERTS, true)

    fun setCallAlertsEnabled(c: Context, value: Boolean) {
        sp(c).edit().putBoolean(KEY_CALL_ALERTS, value).apply()
    }

    private const val KEY_CALL_ALERTS = "call_alerts_enabled"

    /** v1.0.20 중복 기록 정리를 이미 했는가 — 하루에 한 번이 아니라 판당 한 번만 돌게 한다. */
    fun dedupeMigrationDone(c: Context): Boolean = sp(c).getBoolean(KEY_MIGRATED_DEDUPE_V20, false)

    fun setDedupeMigrationDone(c: Context, done: Boolean = true) {
        sp(c).edit().putBoolean(KEY_MIGRATED_DEDUPE_V20, done).apply()
    }

    private const val KEY_MIGRATED_DEDUPE_V20 = "migrated_dedupe_v20"

    /**
     * v1.0.22 정리를 이미 했는가 — **v1.0.20 표시와 별개**다.
     *
     * v1.0.20 정리를 이미 마친 기기(v1.0.20·21)에서도 30분 창 병합과 `도착지 → 도착지 ?` 가짜 줄 삭제를
     * 한 번 더 돌려야 지난 기록이 바로잡힌다(사용자 스크린샷 2026-12-11: 23건 · 859,360원).
     */
    fun dedupeMigrationDoneV22(c: Context): Boolean = sp(c).getBoolean(KEY_MIGRATED_DEDUPE_V22, false)

    fun setDedupeMigrationDoneV22(c: Context, done: Boolean = true) {
        sp(c).edit().putBoolean(KEY_MIGRATED_DEDUPE_V22, done).apply()
    }

    private const val KEY_MIGRATED_DEDUPE_V22 = "migrated_dedupe_v22"

    /**
     * v1.0.28 정리(예약콜 목록 가짜 운행·수신 콜 삭제)를 이미 했는가 — 또 다른 판당 한 번짜리 표시다.
     *
     * v1.0.22 정리를 마친 기기에도 예약콜 목록을 보며 쌓인 `→ 예약콜 리스트` 줄이 남아 있어서,
     * 업데이트 뒤 한 번 더 훑어 지워야 매출 합계가 바로잡힌다(사용자 스크린샷 2026-12-12: 52건 · 1,616,208원).
     */
    fun dedupeMigrationDoneV28(c: Context): Boolean = sp(c).getBoolean(KEY_MIGRATED_DEDUPE_V28, false)

    fun setDedupeMigrationDoneV28(c: Context, done: Boolean = true) {
        sp(c).edit().putBoolean(KEY_MIGRATED_DEDUPE_V28, done).apply()
    }

    private const val KEY_MIGRATED_DEDUPE_V28 = "migrated_dedupe_v28"

    /**
     * v1.0.30 정리(제휴(070) 가짜 운행·비정상 소액 줄 삭제)를 이미 했는가 — 판당 한 번짜리 표시.
     *
     * v1.0.28 정리를 마친 기기에도 `제휴(070)` 콜 제안·전화연결 화면이 남긴 0분 운행 줄이
     * 하루 7건씩 남아 실제 운행(14건)보다 많았다(사용자 스크린샷 2026-12-12: 24건).
     * 업데이트 뒤 한 번 더 훑어 정리한다.
     */
    fun dedupeMigrationDoneV30(c: Context): Boolean = sp(c).getBoolean(KEY_MIGRATED_DEDUPE_V30, false)

    fun setDedupeMigrationDoneV30(c: Context, done: Boolean = true) {
        sp(c).edit().putBoolean(KEY_MIGRATED_DEDUPE_V30, done).apply()
    }

    private const val KEY_MIGRATED_DEDUPE_V30 = "migrated_dedupe_v30"

    /**
     * v1.0.31 정리(운행 시간이 남지 않은 `제휴(070)` 줄 삭제)를 이미 했는가 — 또 다른 판당 한 번짜리 표시다.
     *
     * v1.0.30이 표시를 이미 올려 버린 기기에서는 그때 빠진 줄(운행 시작·완료 중 한쪽 시각만 찍힌
     * `운행 —` 제휴(070) 줄)이 그대로 남았다(사용자 스크린샷 2026-12-12 `IMG_8964`: `#9~#14` 6건).
     * 업데이트 뒤 한 번 더 훑어 지워야 매출 합계가 바로잡힌다.
     */
    fun dedupeMigrationDoneV31(c: Context): Boolean = sp(c).getBoolean(KEY_MIGRATED_DEDUPE_V31, false)

    fun setDedupeMigrationDoneV31(c: Context, done: Boolean = true) {
        sp(c).edit().putBoolean(KEY_MIGRATED_DEDUPE_V31, done).apply()
    }

    private const val KEY_MIGRATED_DEDUPE_V31 = "migrated_dedupe_v31"

    fun proTier(c: Context): Boolean = sp(c).getBoolean("pro_tier", true)

    /**
     * 기사 등급 — AI 분석 순번을 셀 때 어떤 콜을 모수로 넣을지 (v1.0.21).
     *
     * 카카오T **프로 기사**만 `프리미엄` 콜을 받고, 로지·콜마너 **법인 기사**만 `법인` 콜을 받는다.
     * 둘 다 기본은 꺼짐(일반 기사) — 받을 수 없는 콜을 빼고 일반 콜만으로 순위를 센다.
     */
    fun driverPro(c: Context): Boolean = sp(c).getBoolean(KEY_DRIVER_PRO, false)

    fun setDriverPro(c: Context, value: Boolean) {
        sp(c).edit().putBoolean(KEY_DRIVER_PRO, value).apply()
    }

    fun driverCorp(c: Context): Boolean = sp(c).getBoolean(KEY_DRIVER_CORP, false)

    fun setDriverCorp(c: Context, value: Boolean) {
        sp(c).edit().putBoolean(KEY_DRIVER_CORP, value).apply()
    }

    private const val KEY_DRIVER_PRO = "driver_pro"
    private const val KEY_DRIVER_CORP = "driver_corp"

    fun rankThreshold(c: Context): Int = sp(c).getInt("rank_threshold", 3)

    fun distLimitMeters(c: Context): Int {
        val raw = sp(c).getString("dist_limit", DEFAULT_RADIUS_M.toString()) ?: ""
        return raw.toIntOrNull()?.takeIf { RADII.contains(it) } ?: DEFAULT_RADIUS_M
    }

    /** 탐색 반경은 500m·1km 두 값만 받는다. 그 밖의 값은 기본값으로 돌린다. */
    fun setDistLimitMeters(c: Context, meters: Int) {
        val value = if (RADII.contains(meters)) meters else DEFAULT_RADIUS_M
        sp(c).edit().putString("dist_limit", value.toString()).apply()
    }

    /** 화면에 쓰는 반경 이름 — 500m · 1km */
    fun radiusLabel(meters: Int): String = if (meters >= 1000) "1km" else "500m"

    fun radiusLabel(c: Context): String = radiusLabel(distLimitMeters(c))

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

    /** 운행일지 AI 분석의 운행 스타일(⚡삥 · 🚗중거리 · 🛣장거리 · 🔀믹스). 기본 믹스. */
    fun runStyle(c: Context): RunStyle = RunStyle.fromId(sp(c).getString("log_run_style", null))

    fun setRunStyle(c: Context, style: RunStyle) {
        sp(c).edit().putString("log_run_style", style.id).apply()
    }

    /** 배정 완료 화면을 운행일지에 자동 기록할지. */
    fun logbookEnabled(c: Context): Boolean = sp(c).getBoolean("logbook_enabled", true)

    fun setLogbookEnabled(c: Context, value: Boolean) {
        sp(c).edit().putBoolean("logbook_enabled", value).apply()
    }

    /**
     * 직전 콜이 끝난 자리(좌표·시각) — 다음 콜의 '자리이동' 거리를 재는 기준.
     * 기기에만 남고 서버로 나가지 않는다.
     */
    fun setLastRideEnd(c: Context, lat: Double?, lng: Double?, atMs: Long) {
        val e = sp(c).edit()
        if (lat == null || lng == null || lat.isNaN() || lng.isNaN()) {
            e.remove("last_end_lat").remove("last_end_lng").remove("last_end_at")
        } else {
            e.putString("last_end_lat", lat.toString())
                .putString("last_end_lng", lng.toString())
                .putLong("last_end_at", atMs)
        }
        e.apply()
    }

    fun lastRideEndLat(c: Context): Double? = sp(c).getString("last_end_lat", null)?.toDoubleOrNull()

    fun lastRideEndLng(c: Context): Double? = sp(c).getString("last_end_lng", null)?.toDoubleOrNull()

    fun lastRideEndAt(c: Context): Long = sp(c).getLong("last_end_at", 0L)

    // ------------------------------------------------- 복귀 거점(영업 거점·퇴근 지역)

    /** 콜 타러 돌아갈 중심지 스팟 key — 비어 있으면 가까운 서울 허브를 쓴다. */
    fun workSpot(c: Context): String? =
        ReturnCatalog.migrateKey(sp(c).getString("return_work_spot", null))

    fun setWorkSpot(c: Context, key: String?) {
        sp(c).edit().putString("return_work_spot", key?.takeIf { it.isNotBlank() } ?: "").apply()
    }

    /** 일 마치고 집으로 갈 동네 스팟 key. */
    fun homeSpot(c: Context): String? =
        ReturnCatalog.migrateKey(sp(c).getString("return_home_spot", null))

    fun setHomeSpot(c: Context, key: String?) {
        sp(c).edit().putString("return_home_spot", key?.takeIf { it.isNotBlank() } ?: "").apply()
    }

    // ------------------------------------------------------ 시작 전 권한 안내

    /**
     * '나중에'를 눌러 권한 안내 다이얼로그를 미뤄 둔 시간(ms). 미룬 적 없으면 0.
     *
     * 미뤄도 레이더는 잠긴 체제로 남고(온보딩 가람막), 다이얼로그만 잠시 조용해진다.
     * 다음에 앱을 켜면 다시 묻는다.
     */
    fun permissionDialogSnoozeUntil(c: Context): Long = sp(c).getLong("perm_snooze_until", 0L)

    fun snoozePermissionDialog(c: Context, nowMs: Long = System.currentTimeMillis()) {
        sp(c).edit().putLong("perm_snooze_until", nowMs + PERM_SNOOZE_MS).apply()
    }

    fun clearPermissionDialogSnooze(c: Context) {
        sp(c).edit().remove("perm_snooze_until").apply()
    }

    fun permissionDialogSnoozed(c: Context, nowMs: Long = System.currentTimeMillis()): Boolean =
        permissionDialogSnoozeUntil(c) > nowMs

    /** '나중에'의 유예 시간 — 이 시간이 지나면 앱을 열 때 다시 묻는다. */
    const val PERM_SNOOZE_MS = 6L * 60L * 60L * 1000L
}
