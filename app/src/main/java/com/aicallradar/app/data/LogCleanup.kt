package com.aicallradar.app.data

import android.content.Context
import android.util.Log

/**
 * 업데이트 뒤 한 번씩 도는 기록 정리 (v1.0.20 → v1.0.22).
 *
 * v1.0.19 까지는 배정 화면·도착알림 화면이 다시 그려질 때마다 같은 콜이 운행일지·수신 콜에
 * 두 줄로 쌓였다. 새 버전은 그 재기록을 막지만, 폰에 이미 쌓인 지난 기록은 그대로 남는다.
 * 그래서 앱(또는 접근성 서비스)이 처음 뜰 때 한 번만 기기 안 파일을 훑어 중복 줄을 합친다.
 *
 * v1.0.22 는 **따로 한 번 더** 돈다([Prefs.dedupeMigrationDoneV22]) — v1.0.20 정리를 이미 마친
 * 기기에서도 ① 배정 뒤 5~30분 지나 생긴 두 번째 줄을 합치고 ② `도착지 → 도착지 ?` 같은
 * 라벨·미완성 가짜 줄을 지워 매출 합계를 바로잡는다(사용자 제보 2026-12-11).
 *
 * 표시를 먼저 올리지 않고, 정리가 끝난 뒤에 올린다 — 중간에 앱이 죽으면 다음에 다시 시도한다.
 */
object LogCleanup {
    private const val TAG = "LogCleanup"

    /** 정리가 필요하면 한 번 돌리고, 합치거나 지워 없앤 줄 수를 돌려준다. */
    @Synchronized
    fun ensureMigrated(c: Context): Int {
        val needV20 = !Prefs.dedupeMigrationDone(c)
        val needV22 = !Prefs.dedupeMigrationDoneV22(c)
        if (!needV20 && !needV22) return 0
        val rides = try {
            DrivingLogRepository.migrateDuplicates(c)
        } catch (t: Throwable) {
            Log.w(TAG, "driving log cleanup failed", t)
            0
        }
        // 수신 콜 정리는 v1.0.20 에서 이미 끝난 기기에서는 다시 돌리지 않는다(새 콜을 건드리지 않게).
        val calls = if (needV20) {
            try {
                CallLogStore.migrateDuplicates(c)
            } catch (t: Throwable) {
                Log.w(TAG, "call log cleanup failed", t)
                0
            }
        } else {
            0
        }
        if (needV20) Prefs.setDedupeMigrationDone(c)
        Prefs.setDedupeMigrationDoneV22(c)
        if (rides > 0 || calls > 0) {
            Log.i(TAG, "duplicate rows cleaned — rides=$rides calls=$calls")
        }
        return rides + calls
    }

    /** 테스트용 — 표시를 지워 다시 돌게 한다. */
    @Synchronized
    fun resetForTest(c: Context) {
        Prefs.setDedupeMigrationDone(c, false)
        Prefs.setDedupeMigrationDoneV22(c, false)
    }
}
