package com.aicallradar.app.data

import android.content.Context
import android.util.Log

/**
 * 업데이트 뒤 한 번씩 도는 기록 정리 (v1.0.20 → v1.0.22 → v1.0.28 → v1.0.30).
 *
 * v1.0.19 까지는 배정 화면·도착알림 화면이 다시 그려질 때마다 같은 콜이 운행일지·수신 콜에
 * 두 줄로 쌓였다. 새 버전은 그 재기록을 막지만, 폰에 이미 쌓인 지난 기록은 그대로 남는다.
 * 그래서 앱(또는 접근성 서비스)이 처음 뜰 때 한 번만 기기 안 파일을 훑어 중복 줄을 합친다.
 *
 * v1.0.22 는 **따로 한 번 더** 돈다([Prefs.dedupeMigrationDoneV22]) — v1.0.20 정리를 이미 마친
 * 기기에서도 ① 배정 뒤 5~30분 지나 생긴 두 번째 줄을 합치고 ② `도착지 → 도착지 ?` 같은
 * 라벨·미완성 가짜 줄을 지워 매출 합계를 바로잡는다(사용자 제보 2026-12-11).
 *
 * v1.0.28 도 **또 따로** 돈다([Prefs.dedupeMigrationDoneV28]) — 카카오 T 대리에서 예약콜 목록을
 * 열어 보기만 해도 생긴 `프리미엄 → 예약콜 리스트` 같은 가짜 운행·수신 콜을 지운다
 * (사용자 제보 2026-12-12: 하루 52건 · 1,616,208원).
 *
 * v1.0.30 도 **또 따로** 돈다([Prefs.dedupeMigrationDoneV30]) — `제휴(070)` 콜 제안·전화연결 화면이
 * 남긴 0분 운행 줄과 8,000원 미만의 가짜 금액(`4,888원`)을 지운다
 * (사용자 제보 2026-12-12: 일지 24건 · 실제 운행 14건).
 *
 * v1.0.31 도 **또 따로** 돈다([Prefs.dedupeMigrationDoneV31]) — v1.0.30 이 표시를 올린 뒤에도
 * 운행 시작·완료 중 **한쪽 시각만 찍혀 `운행 —` 로 보이는 `제휴(070)` 줄**이 남았다
 * (사용자 스크린샷 2026-12-12 `IMG_8964`: `#9~#14` 6건). 실제 운행 시간이 없는 제휴 줄을 지운다.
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
        val needV28 = !Prefs.dedupeMigrationDoneV28(c)
        val needV30 = !Prefs.dedupeMigrationDoneV30(c)
        val needV31 = !Prefs.dedupeMigrationDoneV31(c)
        if (!needV20 && !needV22 && !needV28 && !needV30 && !needV31) return 0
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
        // v1.0.28 — 예약콜 목록 화면이 남긴 가짜 줄만 골라 지운다(정상 운행은 건드리지 않는다).
        val fakes = if (needV28) {
            val r = try {
                DrivingLogRepository.purgeReservedFakeRows(c)
            } catch (t: Throwable) {
                Log.w(TAG, "reserved fake rides purge failed", t)
                -1
            }
            val k = try {
                CallLogStore.purgeReservedFakeCalls(c)
            } catch (t: Throwable) {
                Log.w(TAG, "reserved fake calls purge failed", t)
                -1
            }
            // 둘 다 실패하면 표시를 올리지 않고 다음 실행에서 다시 시도한다.
            if (r < 0 && k < 0) {
                -1
            } else {
                maxOf(r, 0) + maxOf(k, 0)
            }
        } else {
            0
        }
        // v1.0.30 — 제휴(070) 콜 제안 화면이 남긴 0분 운행·비정상 소액 줄을 지운다.
        // v1.0.31 — 운행 시작·완료 중 한쪽 시각만 찍힌 `운행 —` 제휴(070) 줄까지 지운다.
        // 운행 시간이 있는 줄과 손으로 넣은 줄은 [RideMerge.isOfferFakeRow] 가 걸러 낸다.
        val offers = if (needV30 || needV31) {
            try {
                DrivingLogRepository.purgeOfferFakeRows(c)
            } catch (t: Throwable) {
                Log.w(TAG, "partner offer rides purge failed", t)
                -1
            }
        } else {
            0
        }
        if (needV20) Prefs.setDedupeMigrationDone(c)
        Prefs.setDedupeMigrationDoneV22(c)
        if (needV28 && fakes >= 0) Prefs.setDedupeMigrationDoneV28(c)
        if (needV30 && offers >= 0) Prefs.setDedupeMigrationDoneV30(c)
        if (needV31 && offers >= 0) Prefs.setDedupeMigrationDoneV31(c)
        if (rides > 0 || calls > 0 || fakes > 0 || offers > 0) {
            Log.i(TAG, "duplicate rows cleaned — rides=$rides calls=$calls fake=$fakes offer=$offers")
        }
        return rides + calls + maxOf(fakes, 0) + maxOf(offers, 0)
    }

    /** 테스트용 — 표시를 지워 다시 돌게 한다. */
    @Synchronized
    fun resetForTest(c: Context) {
        Prefs.setDedupeMigrationDone(c, false)
        Prefs.setDedupeMigrationDoneV22(c, false)
        Prefs.setDedupeMigrationDoneV28(c, false)
        Prefs.setDedupeMigrationDoneV30(c, false)
        Prefs.setDedupeMigrationDoneV31(c, false)
    }
}
