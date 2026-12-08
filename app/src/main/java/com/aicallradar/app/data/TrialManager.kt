package com.aicallradar.app.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * PRO 이용권 관리.
 *  - 설치 후 7일 무료 체험 (PRO 무료 체험 D-7 ~ D-1)
 *  - 지인 무료 코드: 1코드 = 1대 기기. 서버(/api/redeem-code)에 기기 ID 와 함께 확인한다.
 *  - 서버가 없거나 응답하지 않으면 기본 코드(ZERO-VIP, SINKINGDOM-PRO)에 한해 로컬로 열어 준다.
 *  - 그 외에는 BASIC(무료)
 */
object TrialManager {

    const val TRIAL_DAYS = 7
    private const val DAY_MS = 24L * 60L * 60L * 1000L

    private const val NAME = "aicall_trial"
    private const val KEY_START = "trial_start_at"
    private const val KEY_VIP_CODE = "vip_code"
    private const val KEY_VIP_AT = "vip_unlocked_at"
    private const val KEY_VIP_VERIFIED = "vip_verified"
    private const val KEY_VIP_DEVICE = "vip_device"

    /** 서버 없이도 쓸 수 있는 기본 지인 코드(사장님 직접 발급용). */
    val LOCAL_CODES: List<String> = listOf(
        "ZERO-VIP",
        "SINKINGDOM-PRO"
    )

    enum class Tier { TRIAL, VIP, BASIC }

    data class Status(
        val tier: Tier,
        val daysLeft: Int,
        val badge: String,
        val title: String,
        val detail: String,
        val isPro: Boolean
    )

    sealed class RedeemResult {
        /** verifiedByServer=false 면 서버 확인 없이 로컬 코드로 열린 것. */
        data class Ok(val verifiedByServer: Boolean) : RedeemResult()

        /** reason: invalid · already_used · offline · error */
        data class Failed(val reason: String, val message: String) : RedeemResult()
    }

    private val pool = Executors.newSingleThreadExecutor { r ->
        Thread(r, "call-radar-redeem").apply { isDaemon = true }
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    private fun sp(c: Context): SharedPreferences =
        c.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    /** 앱을 처음 연 시각을 한 번만 기록한다. */
    fun ensureStart(c: Context): Long {
        val s = sp(c)
        val existing = s.getLong(KEY_START, 0L)
        if (existing > 0L) return existing
        val now = System.currentTimeMillis()
        s.edit().putLong(KEY_START, now).apply()
        return now
    }

    fun vipCode(c: Context): String? = sp(c).getString(KEY_VIP_CODE, null)

    fun vipVerifiedByServer(c: Context): Boolean =
        sp(c).getString(KEY_VIP_VERIFIED, "local") == "server"

    fun status(c: Context): Status {
        val now = System.currentTimeMillis()
        val start = ensureStart(c)
        val vip = vipCode(c)
        if (!vip.isNullOrBlank()) {
            val byServer = vipVerifiedByServer(c)
            return Status(
                tier = Tier.VIP,
                daysLeft = -1,
                badge = "PRO (지인 무료)",
                title = "PRO 지인 무료 이용 중",
                detail = if (byServer) {
                    "등록 코드 " + vip + " · 서버에서 1회용 확인 완료 · 기간 제한 없음"
                } else {
                    "등록 코드 " + vip + " · 서버 미연결로 기기에만 등록됨 · 기간 제한 없음"
                },
                isPro = true
            )
        }

        val elapsed = now - start
        val remain = TRIAL_DAYS * DAY_MS - elapsed
        if (remain > 0L) {
            val usedDays = (elapsed / DAY_MS).toInt()
            val daysLeft = (TRIAL_DAYS - usedDays).coerceIn(1, TRIAL_DAYS)
            return Status(
                tier = Tier.TRIAL,
                daysLeft = daysLeft,
                badge = "PRO 무료 체험 D-" + daysLeft,
                title = "PRO 무료 체험 D-" + daysLeft + " · " + daysLeft + "일 남음",
                detail = "7일 무료 체험이 끝나면 자동으로 BASIC(무료)로 바뀝니다",
                isPro = true
            )
        }

        return Status(
            tier = Tier.BASIC,
            daysLeft = 0,
            badge = "BASIC (무료)",
            title = "BASIC (무료) 이용 중",
            detail = "무료 체험이 끝났습니다. 지인 무료 코드를 넣으면 PRO가 열립니다",
            isPro = false
        )
    }

    fun isPro(c: Context): Boolean = status(c).isPro

    /**
     * 지인 코드 등록. 1코드 = 1기기 확인을 서버에 맡기고, 결과를 콜백(메인 스레드)으로 준다.
     * 네트워크는 백그라운드에서 처리하므로 UI 를 막지 않는다.
     */
    fun redeemAsync(c: Context, rawCode: String, onDone: (RedeemResult) -> Unit) {
        val code = rawCode.trim().uppercase()
        if (code.isEmpty()) {
            onDone(RedeemResult.Failed("invalid", "코드를 입력해 주세요"))
            return
        }
        val app = c.applicationContext
        val device = Prefs.ensureDeviceId(app)
        pool.execute {
            val result = tryRedeemOnServer(app, code, device)
            val finalResult = when (result) {
                is RedeemResult.Ok -> {
                    if (result.verifiedByServer) saveVip(app, code, "server", device)
                    result
                }

                is RedeemResult.Failed -> {
                    if (result.reason == "invalid" || result.reason == "already_used") {
                        result
                    } else if (LOCAL_CODES.contains(code)) {
                        // 서버 미연결/미배포 → 기본 코드만 로컬로 열어 준다
                        saveVip(app, code, "local", device)
                        RedeemResult.Ok(verifiedByServer = false)
                    } else {
                        result
                    }
                }
            }
            mainHandler.post { onDone(finalResult) }
        }
    }

    private fun saveVip(c: Context, code: String, verified: String, device: String) {
        sp(c).edit()
            .putString(KEY_VIP_CODE, code)
            .putLong(KEY_VIP_AT, System.currentTimeMillis())
            .putString(KEY_VIP_VERIFIED, verified)
            .putString(KEY_VIP_DEVICE, device)
            .apply()
    }

    private fun tryRedeemOnServer(c: Context, code: String, device: String): RedeemResult {
        val base = Prefs.serverUrl(c).trim().trimEnd('/')
        if (base.isEmpty()) {
            return RedeemResult.Failed("offline", "서버 주소가 비어 있어 코드를 확인할 수 없습니다")
        }
        var conn: HttpURLConnection? = null
        try {
            val body = JSONObject()
                .put("code", code)
                .put("device_id", device)
                .toString()
            conn = (URL("$base/api/redeem-code").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 4000
                readTimeout = 4000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val statusCode = conn.responseCode
            val stream = if (statusCode in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (statusCode !in 200..299) {
                return RedeemResult.Failed("offline", "코드 확인 서버에 연결하지 못했습니다 (HTTP $statusCode)")
            }
            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                return RedeemResult.Failed("offline", "코드 확인 응답을 읽지 못했습니다")
            }
            val ok = json.optBoolean("ok", false)
            if (ok) return RedeemResult.Ok(verifiedByServer = true)
            val reason = json.optString("reason", "invalid")
            val message = when (reason) {
                "already_used" -> "이미 다른 기기에서 사용된 코드입니다"
                "invalid" -> "사용할 수 없는 코드입니다"
                else -> "코드를 등록할 수 없습니다 (" + reason + ")"
            }
            return RedeemResult.Failed(reason, message)
        } catch (e: Exception) {
            return RedeemResult.Failed("offline", "서버에 연결하지 못했습니다: " + e.javaClass.simpleName)
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }
}
