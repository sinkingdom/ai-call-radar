package com.aicallradar.app.data

/**
 * 이미 쌓인 운행일지의 **같은 콜 두 줄**과 **가짜 줄**을 가리는 규칙 (v1.0.22).
 *
 * 사용자 제보(2026-12-11, 스크린샷 `IMG_8923`): 하루 23건 · 859,360원으로 매출이 부풀었고,
 * 그 안에 `도착지 → 도착지 ?` 라는 줄이 여러 개(36,000P·39,200P·54,400P·76,640P) 섞여 있었다.
 *
 * 왜 그런 줄이 남았나 —
 * - v1.0.17 이전 파서는 `출발지`·`도착지` **라벨만 있는 화면**(주소가 아직 안 뜬 콜 카드)에서
 *   다음 줄 `도착지` 를 출발지로 읽었다. 그래서 출발지가 라벨 글자 그대로인 줄이 생겼다.
 * - 배정 뒤 **5~30분** 지나 `도착알림`·`운행종료` 를 누른 화면이 다시 배정 화면으로 읽히며
 *   두 번째 줄이 생겼다. v1.0.20 마이그레이션은 5분 창만 봐서 그 줄들은 그대로 남았다.
 *
 * 그래서 이 판의 한 번짜리 정리는 창을 30분으로 넓히되, **서로 다른 정상 운행 2건**은
 * 절대 합치지 않도록 안전 조건을 둔다([shouldMerge]).
 */
object RideMerge {

    /** 같은 콜의 두 번째 줄이 생기는 시간 — 배정 → 도착알림/운행종료까지 5~30분. */
    const val WINDOW_MS = 30L * 60L * 1000L

    /**
     * 완전히 같은 요금으로 아주 짧은 간격에 연달아 기록된 줄.
     * 앞 줄이 정상 운행을 마친 뒤 새 콜을 탄 것이 아니면 같은 콜의 잔여 화면이다.
     */
    const val SAME_FARE_WINDOW_MS = 10L * 60L * 1000L

    /** 앞 줄이 '정상 운행'을 했다고 볼 최소 운행 시간(분). 이보다 짧으면 잔여 화면으로 본다. */
    const val REAL_RIDE_MIN = 5

    /**
     * 대리 운행 한 건의 최소 요금 (v1.0.30).
     *
     * 제휴(070) 콜 화면의 전화번호 `070-4888-1234` 에서 `4888` 만 잘려 `4,888원` 짜리 가짜 운행이
     * 운행일지에 생겼다(사용자 스크린샷 `IMG_8953` #12). 대리 기본요금은 8,000원 아래로 내려가지 않는다.
     */
    const val MIN_RIDE_FARE = 8000

    /**
     * 주소 칸에 찍힌 라벨·버튼·상태 문구 — **주소가 아니다**.
     *
     * `도착지`·`출발지` 같은 라벨만 있는 칸, `바로 길안내`·`도착알림`·`도착완료` 같은 버튼 글자가
     * 주소로 저장된 옛 기록을 찾아내는 데 쓴다([isNoiseAddress]).
     */
    private val NOISE_WORDS = listOf(
        "출발", "출발지", "도착", "도착지", "픽업", "승차지", "하차지", "목적지",
        "바로길안내", "길안내", "도착알림", "도착완료", "출발지도착", "고객에게도착알림",
        "고객에게도착", "고객도착", "내반경", "반경내", "운행중", "운행시작", "탑승완료",
        "운행완료", "운행종료", "정산완료", "정산내역", "대기중", "배정완료", "배정취소",
        "상세배차정보", "확인중", "수집대기", "콜대기", "없음"
    )

    private val NOISE = NOISE_WORDS.toSet()

    /** 주소 칸 끝에 붙는 화살표·기호 — 라벨만 있는 칸을 알아볼 때 떼어 낸다. */
    private val EDGE_CHARS = charArrayOf(
        ' ', '\u00A0', ':', '-', '·', '>', '|', '\u2026', '.', ',', '(', ')', '[', ']',
        '∨', '⌄', '▼', '▽', '﹀', 'ᐯ', 'V', 'v', '↓', '☰', '⋮'
    )

    /** 공백·기호를 떼고 남은 글자 — `도착지 ▼` → `도착지`. */
    fun compact(text: String): String =
        text.replace(" ", "").replace("\u00A0", "").trim(*EDGE_CHARS)

    /**
     * 이 칸이 주소가 아니라 라벨·버튼·상태 문구인가 — `도착지`, `바로 길안내`, `도착알림` …
     * 주소(도로명·건물명·동네 이름)는 여기에 걸리지 않는다.
     */
    fun isNoiseAddress(text: String): Boolean {
        val t = compact(text)
        if (t.isEmpty()) return false
        // 등급 배지(`프리미엄`)·화면 이름(`예약콜 리스트`)은 주소 칸에 들어갈 수 없다(v1.0.28).
        if (ScreenLabels.isGradeLabel(text) || ScreenLabels.isReservedLabel(text)) return true
        if (NOISE.contains(t)) return true
        // `도착지:` `출발지 2026-12-11` 처럼 라벨 뒤에 기호·날짜만 붙은 칸도 주소가 아니다.
        for (w in NOISE_WORDS) {
            if (!t.startsWith(w)) continue
            val rest = t.substring(w.length)
            if (rest.isEmpty()) return true
            if (rest.all { it.isDigit() || it == '-' || it == '/' || it == '.' }) return true
        }
        return false
    }

    /** 주소 칸이 비었거나 라벨 문구인가 — 아직 못 읽은 칸. */
    fun isPlaceholder(text: String): Boolean = text.isBlank() || isNoiseAddress(text)

    /**
     * 이 줄이 **운행일지에 남길 수 없는 가짜 줄**인가 (v1.0.22).
     *
     * - 출발지·도착지가 라벨/버튼 문구로 찍힌 줄 (`도착지 → 도착지 ?`)
     * - 도착지가 비어 있으면서 운행 시작·완료 기록도 없는 미완성 줄
     * 손으로 넣은 줄(`auto=false`)과 제외 표시한 줄은 사용자의 기록이므로 건드리지 않는다.
     */
    fun isFakeRow(e: RideEntry): Boolean {
        if (!e.auto || e.excluded) return false
        if (isReservedFakeRow(e)) return true
        if (isNoiseAddress(e.origin) || isNoiseAddress(e.destination)) return true
        if (e.startedAt == 0L && e.completedAt == 0L) {
            if (e.origin.isBlank() || e.destination.isBlank()) return true
        }
        return false
    }

    /**
     * 예약콜 목록을 열어 본 것만으로 생긴 가짜 운행인가 (v1.0.28).
     *
     * 사용자 제보(2026-12-12 `IMG_8948`): `프리미엄 → 예약콜 리스트`, `신사동 → 예약콜 리스트` 가
     * 운행일지에 쌓여 하루 52건·1,616,208원으로 매출이 부풀었다. 화면 이름이 주소 칸에 들어간 줄과
     * 등급 배지가 주소 칸에 들어간 줄은 운행이 아니다 — 업데이트 뒤 한 번 지운다.
     * 손으로 넣은 줄(`auto=false`)은 사용자의 기록이므로 건드리지 않는다.
     */
    fun isReservedFakeRow(e: RideEntry): Boolean {
        if (!e.auto) return false
        return ScreenLabels.isReservedLabel(e.origin) || ScreenLabels.isReservedLabel(e.destination) ||
            ScreenLabels.isGradeLabel(e.origin) || ScreenLabels.isGradeLabel(e.destination)
    }

    /**
     * 제휴(070) 콜 제안·전화연결 화면이 남긴 가짜 운행인가 (v1.0.30 → v1.0.31).
     *
     * 사용자 스크린샷(2026-12-12 `IMG_8953`)의 `#9~#15` — `제휴(070)` 7건이 모두 운행 시간도,
     * 이동 시간도 없이(대기 0~3분) 남아 있었다. 하루 실제 운행 14건인데 일지는 24건이었다.
     * 카카오 T 대리에서 콜을 잡으면 `콜수락 → 도착알림 → 운행시작 → 운행종료` 화면이 이어지고,
     * 잡은 콜은 반드시 운행 시작·완료 시각이 남는다. **운행 시간이 남지 않은 제휴(070) 줄**은
     * 잡지도 않은 콜(제안·전화연결 화면)을 배정 완료로 오인한 가짜 줄이다.
     *
     * 또 `4,888원` 처럼 8,000원 미만의 금액은 대리 요금이 아니라 전화번호·시각의 일부다.
     *
     * **v1.0.31** — v1.0.30 은 `startedAt > 0L || completedAt > 0L` 이면 무조건 지키도록 막아서,
     * 화면에 `운행 —` 로 보이는 줄(한쪽 시각만 찍혔거나 완료가 시작보다 앞선 0분 운행)이
     * 청소에서 빠졌다(사용자 스크린샷 2026-12-12 `IMG_8964`: `#9~#14` 6건이 그대로 남음).
     * 그래서 **실제로 달린 운행 시간이 있을 때만**([rideMin] 이 1분 이상) 지키고, 그 밖에는 지운다.
     *
     * 안전 조건 — 손으로 넣은 줄(`auto=false`), 제외 표시한 줄, 실제 운행 시간이 있는 줄,
     * 이동·운행 거리가 잡힌 줄, 사용자가 팁·경유비를 고쳐 넣은 줄은 절대 건드리지 않는다.
     */
    fun isOfferFakeRow(e: RideEntry): Boolean {
        if (!e.auto || e.excluded) return false
        // 운행 시작·완료가 **둘 다** 있고 1분 이상 달린 줄만 실제 운행으로 지킨다.
        // 한쪽 시각만 찍힌 줄은 화면에 `운행 —` 로 보이는 미완성 줄이다(v1.0.31).
        if (e.durationMin() != null) return false
        if (e.pickupDistM != null || e.rideDistKm != null) return false
        if (e.tip != 0 || e.stopover != 0 || e.transit != 0 || e.memo.isNotBlank()) return false
        if (e.fare in 1 until MIN_RIDE_FARE) return true
        return e.grade == CallType.PARTNER.id
    }

    /**
     * 이웃한 두 줄(앞 줄 [earlier])이 같은 콜의 두 번째 줄인가.
     *
     * 30분 안 + 앱이 같고 + 요금이 같을 때(한쪽 요금을 못 읽었으면 요금으로는 못 가른다) 아래 하나면 합친다.
     * ① 출발지·도착지가 **양쪽 다** 맞는 같은 콜([RideDedupe.sameCall])
     * ② 출발지·도착지 중 **한쪽만이라도** 같은 동네
     * ③ 앞 줄이나 뒤 줄 주소에 `바로 길안내`·`도착알림` 같은 오인식 문구가 섞임
     * ④ 10분 안 **완전 동일 요금**이고 앞 줄이 정상 운행(5분 이상)을 마친 기록이 없음
     *
     * 다만 두 줄이 **각각 실제로 5분 이상 운행을 마친 기록**을 가지고 있으면 서로 다른 운행이므로
     * 같은 콜(①)일 때만 합친다 — 앞 콜을 끝내고 10분 뒤 같은 동네에서 같은 요금 콜을 새로 잡은
     * 경우를 잃지 않기 위해서다.
     */
    fun shouldMerge(earlier: RideEntry, later: RideEntry): Boolean {
        if (earlier.id == later.id) return false
        if (!earlier.auto || !later.auto) return false
        if (earlier.excluded || later.excluded) return false
        if (earlier.app != later.app) return false
        val gap = later.acceptedAt - earlier.acceptedAt
        if (gap < 0L || gap > WINDOW_MS) return false
        if (earlier.fare > 0 && later.fare > 0 && !CallDedupe.faresMatch(earlier.fare, later.fare)) return false

        if (RideDedupe.sameCall(
                RideDedupe.RideScreen.of(earlier),
                RideDedupe.RideScreen.of(later)
            )
        ) {
            return true
        }
        // 둘 다 실제 운행(5분 이상)을 마친 기록이면 다른 콜이다.
        if (looksLikeRealRide(earlier) && looksLikeRealRide(later)) return false
        // 양쪽 도착지가 다 읽혔는데 서로 다른 곳이면 같은 동네에서 다른 목적지로 간 진짜 다음 콜이다
        // (`묵동 먹골역 → 소망어린이공원` / `묵동 먹골역 → 중랑구청`, 같은 요금 90초).
        val destsRead = !isPlaceholder(earlier.destination) && !isPlaceholder(later.destination)
        val destDiffers = destsRead &&
            !samePlace(earlier.destination, later.destination) &&
            !sameAddress(earlier.destination, later.destination)
        // ② 출발지·도착지 중 한쪽이라도 같은 동네
        if (sharesPlace(earlier, later) && !destDiffers) return true
        if (isNoiseAddress(earlier.origin) || isNoiseAddress(earlier.destination) ||
            isNoiseAddress(later.origin) || isNoiseAddress(later.destination)
        ) {
            return true
        }
        if (gap <= SAME_FARE_WINDOW_MS && earlier.fare > 0 && earlier.fare == later.fare) {
            // 앞 줄이 정상 운행을 마쳤으면 새 콜이고, 미완료·0분 운행이면 같은 콜의 잔여 화면이다.
            return !looksLikeRealRide(earlier) && !destDiffers
        }
        return false
    }

    /** 실제로 달린 운행인가 — 완료 시각이 있고 운행(분)이 [REAL_RIDE_MIN] 이상. */
    fun looksLikeRealRide(e: RideEntry): Boolean =
        e.completedAt > 0L && (e.rideMin ?: 0) >= REAL_RIDE_MIN

    /** 두 주소 문구가 같은 곳인가 — 공백을 지우고 한쪽이 다른 쪽을 담고 있으면 같은 곳. */
    private fun sameAddress(a: String, b: String): Boolean {
        val x = compact(a)
        val y = compact(b)
        if (x.length < 2 || y.length < 2) return false
        return x == y || x.contains(y) || y.contains(x)
    }

    /** 두 주소가 같은 구·동을 말하는가. */
    fun samePlace(a: String, b: String): Boolean {
        val pa = CallDedupe.places(a)
        val pb = CallDedupe.places(b)
        return pa.isNotEmpty() && pb.isNotEmpty() && pa.any { it in pb }
    }

    /** 두 줄이 같은 구·동을 하나라도 함께 말하는가. */
    fun sharesPlace(a: RideEntry, b: RideEntry): Boolean {
        val pa = CallDedupe.places(a.origin) + CallDedupe.places(a.destination)
        val pb = CallDedupe.places(b.origin) + CallDedupe.places(b.destination)
        return pa.isNotEmpty() && pb.isNotEmpty() && pa.any { it in pb }
    }

    /**
     * 두 줄을 합칠 때 남길 주소 — 라벨 문구(`도착지`·`바로 길안내`)가 아닌 쪽을 먼저 고르고,
     * 둘 다 쓸 만하면 더 자세히 읽힌(긴) 쪽을 남긴다.
     */
    fun richerAddress(a: String, b: String): String {
        val x = a.trim()
        val y = b.trim()
        val xn = isPlaceholder(x)
        val yn = isPlaceholder(y)
        if (xn && !yn) return y
        if (yn && !xn) return x
        if (xn) return x
        return if (y.length > x.length) y else x
    }
}
