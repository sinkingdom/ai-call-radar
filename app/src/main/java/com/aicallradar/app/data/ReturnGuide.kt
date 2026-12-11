package com.aicallradar.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.aicallradar.app.Notifier
import java.util.Locale

/**
 * 복귀 안내 — 콜을 마친 자리에서 ① 지금 있는 권역의 복귀 거점 ② 그 거점 주변 정류장·지하철역
 * ③ 영업 거점·퇴근 지역까지의 거리를 계산한다.
 *
 * v1.0.26 — 복귀지가 38곳·7권역으로 늘면서, 지금 위치에서 가장 가까운 거점이 속한 권역을 기본
 * 권역으로 잡고, 화면에서 같은 권역의 다른 거점(또는 다른 권역)을 골라 바로 그 거점 기준으로
 * 정류장·역·길찾기를 다시 계산할 수 있게 했다([Result.select]).
 *
 * - 이름·좌표는 [ReturnCatalog] (지도 데이터) 실측값만 쓴다.
 * - 실시간 도착·막차·배차는 공공 API 키가 없어 지어내지 않는다. 숫자는 거리와 도보 환산(70m/분)뿐이고,
 *   실제 노선·도착은 카카오맵·네이버지도 길찾기로 넘긴다.
 */
object ReturnGuide {

    private const val WALK_M_PER_MIN = 70.0
    private const val NEAR_RADIUS_M = 2000.0
    private const val EARTH_R = 6371000.0

    data class Near(
        val name: String,
        val lat: Double,
        val lng: Double,
        val distM: Int,
        val walkMin: Int,
        val from: String
    )

    /** 거점 하나 + 지금 위치에서 그 거점까지의 거리. */
    data class SpotDistance(
        val spot: ReturnCatalog.Spot,
        val distM: Int,
        val walkMin: Int
    )

    /** 권역 하나와 그 안의 거점들(카탈로그 순서 = 가나다 순). */
    data class RegionGroup(val name: String, val spots: List<SpotDistance>)

    data class Target(
        val kind: String,      // "work" | "hub" | "home"
        val label: String,     // 화면 표기: 영업 거점 · 서울 허브 · 퇴근 지역
        val spot: ReturnCatalog.Spot,
        val distM: Int,
        val walkMin: Int
    )

    data class Result(
        val lat: Double,
        val lng: Double,
        /** 지금 위치에서 가장 가까운 거점이 속한 권역 — 화면에서 기본으로 골라 두는 권역. */
        val region: String,
        /** 7권역 전부, 각 권역 안은 가나다 순. */
        val regions: List<RegionGroup>,
        /** 지금 보고 있는 거점(기본 = 가장 가까운 거점). */
        val selected: SpotDistance,
        val nearest: List<ReturnCatalog.Spot>,
        val nearestDistM: Int,
        val targets: List<Target>,
        /** 선택한 거점 주변 버스정류장(가까운 순). */
        val stops: List<Near>,
        /** 선택한 거점 주변 지하철역(가까운 순). */
        val stations: List<Near>,
        /** 지금 서 있는 자리에서 가장 가까운 역·정류장 — 거점까지 걸어가기 전에 탈 교통편. */
        val hereStation: Near?,
        val hereStop: Near?
    ) {
        val selectedRegion: String get() = selected.spot.region
        val primary: Target? get() = targets.firstOrNull()
        val nearestStop: Near? get() = stops.firstOrNull()
        val nearestStation: Near? get() = stations.firstOrNull()

        /** 이 권역의 거점들(가나다 순). */
        fun spotsOf(region: String): List<SpotDistance> =
            regions.firstOrNull { it.name == region }?.spots ?: emptyList()

        /** 같은 화면에서 다른 거점을 골랐을 때 — 그 거점 기준으로 정류장·역을 다시 계산한다. */
        fun select(key: String?): Result {
            val picked = regions.asSequence()
                .flatMap { it.spots.asSequence() }
                .firstOrNull { it.spot.key == key } ?: return this
            if (picked.spot.key == selected.spot.key) return this
            val (stops2, stations2) = nearbyPlaces(picked.spot)
            return copy(selected = picked, stops = stops2, stations = stations2)
        }

        /** 권역 칩을 눌렀을 때 — 그 권역에서 지금 위치와 가장 가까운 거점을 고른다. */
        fun selectRegion(region: String): Result {
            val group = regions.firstOrNull { it.name == region } ?: return this
            val pick = group.spots.minByOrNull { it.distM } ?: return this
            return select(pick.spot.key)
        }

        /** 알림 한 줄: `복귀 강남역 2.3km · 정류장 90m` */
        fun headline(): String {
            val sb = StringBuilder("복귀 ").append(selected.spot.name).append(' ').append(fmtM(selected.distM))
            nearestStop?.let { sb.append(" · 정류장 ").append(fmtM(it.distM)) }
                ?: nearestStation?.let { sb.append(" · 역 ").append(fmtM(it.distM)) }
            return sb.toString()
        }
    }

    fun fmtM(m: Int): String =
        if (m >= 1000) String.format(Locale.KOREA, "%.1fkm", m / 1000.0) else "${m}m"

    fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = p2 - p1
        val dl = Math.toRadians(lng2 - lng1)
        val a = Math.sin(dp / 2) * Math.sin(dp / 2) +
            Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2)
        return 2 * EARTH_R * Math.asin(Math.sqrt(a.coerceIn(0.0, 1.0)))
    }

    private fun walkMin(distM: Double): Int = Math.round(distM / WALK_M_PER_MIN).toInt()

    /** 거점 하나의 정류장·역 — 카탈로그 앵커(같은 이름)에서 꺼낸다. */
    internal fun nearbyPlaces(spot: ReturnCatalog.Spot): Pair<List<Near>, List<Near>> {
        val anchor = ReturnCatalog.anchor(spot.name) ?: return emptyList<Near>() to emptyList()
        val stops = LinkedHashMap<String, Near>()
        for (p in anchor.stops) {
            if (stops.containsKey(p.name)) continue
            val d = distanceM(spot.lat, spot.lng, p.lat, p.lng)
            if (d > NEAR_RADIUS_M) continue
            stops[p.name] = Near(p.name, p.lat, p.lng, d.toInt(), walkMin(d), spot.name)
        }
        val stations = LinkedHashMap<String, Near>()
        for (p in anchor.stations) {
            if (stations.containsKey(p.name)) continue
            val d = distanceM(spot.lat, spot.lng, p.lat, p.lng)
            if (d > NEAR_RADIUS_M) continue
            stations[p.name] = Near(p.name, p.lat, p.lng, d.toInt(), walkMin(d), spot.name)
        }
        return stops.values.sortedBy { it.distM }.take(4) to
            stations.values.sortedBy { it.distM }.take(3)
    }

    /** 지금 서 있는 자리에서 가장 가까운 역·정류장 — 카탈로그 전체를 훑어 2km 안에서 하나씩. */
    private fun hereNearest(lat: Double, lng: Double): Pair<Near?, Near?> {
        var stop: Near? = null
        var station: Near? = null
        for (anchor in ReturnCatalog.anchors) {
            for (p in anchor.stops) {
                val d = distanceM(lat, lng, p.lat, p.lng)
                if (d > NEAR_RADIUS_M) continue
                if (stop == null || d < stop.distM) stop = Near(p.name, p.lat, p.lng, d.toInt(), walkMin(d), anchor.name)
            }
            for (p in anchor.stations) {
                val d = distanceM(lat, lng, p.lat, p.lng)
                if (d > NEAR_RADIUS_M) continue
                if (station == null || d < station.distM) station = Near(p.name, p.lat, p.lng, d.toInt(), walkMin(d), anchor.name)
            }
        }
        return stop to station
    }

    /**
     * 좌표 하나로 복귀 안내를 계산한다. 좌표가 없으면 null.
     *
     * [pickKey] 는 화면에서 고른 거점 key — 없으면 지금 위치에서 가장 가까운 거점을 고른다.
     * 예전 판이 저장해 둔 key(`dongtan_st`·`dongtan_s`·`dst`)는 [ReturnCatalog.migrateKey] 로 옮겨 받는다.
     */
    fun compute(
        lat: Double?,
        lng: Double?,
        workKey: String?,
        homeKey: String?,
        pickKey: String? = null
    ): Result? {
        if (lat == null || lng == null || lat.isNaN() || lng.isNaN()) return null
        if (lat == 0.0 && lng == 0.0) return null

        val ranked = ReturnCatalog.spots
            .map { s ->
                val d = distanceM(lat, lng, s.lat, s.lng)
                SpotDistance(s, d.toInt(), walkMin(d))
            }
            .sortedBy { it.distM }
        val nearest = ranked.first()

        val picked = ReturnCatalog.migrateKey(pickKey)
            ?.let { k -> ranked.firstOrNull { it.spot.key == k } }
            ?: nearest

        val groups = ReturnCatalog.regions.map { name ->
            // 권역 안은 거리 순이 아니라 카탈로그(가나다) 순서 그대로 — 화면 칩 순서가 그것이다.
            RegionGroup(name, ReturnCatalog.spotsIn(name).map { s -> ranked.first { it.spot.key == s.key } })
        }

        val work = ReturnCatalog.spot(ReturnCatalog.migrateKey(workKey))
        val home = ReturnCatalog.spot(ReturnCatalog.migrateKey(homeKey))
        val hubNear = ranked.firstOrNull { it.spot.hub }?.spot

        val targets = ArrayList<Target>(3)
        val workSpot = work ?: hubNear
        if (workSpot != null) {
            val d = distanceM(lat, lng, workSpot.lat, workSpot.lng)
            targets.add(
                Target(
                    kind = if (work != null) "work" else "hub",
                    label = if (work != null) "영업 거점" else "서울 허브",
                    spot = workSpot, distM = d.toInt(), walkMin = walkMin(d)
                )
            )
        }
        if (home != null && home.key != workSpot?.key) {
            val d = distanceM(lat, lng, home.lat, home.lng)
            targets.add(Target("home", "퇴근 지역", home, d.toInt(), walkMin(d)))
        }
        if (hubNear != null && hubNear.key != workSpot?.key && hubNear.key != home?.key) {
            val d = distanceM(lat, lng, hubNear.lat, hubNear.lng)
            targets.add(Target("hub", "서울 허브", hubNear, d.toInt(), walkMin(d)))
        }

        val (stops, stations) = nearbyPlaces(picked.spot)
        val (hereStop, hereStation) = hereNearest(lat, lng)

        return Result(
            lat = lat, lng = lng,
            region = nearest.spot.region,
            regions = groups,
            selected = picked,
            nearest = ranked.take(2).map { it.spot },
            nearestDistM = nearest.distM,
            targets = targets,
            stops = stops,
            stations = stations,
            hereStation = hereStation,
            hereStop = hereStop
        )
    }

    /** 운행 완료 뒤 알림 — 가장 가까운 복귀 거점 + 그 거점 주변 정류장/역. */
    fun notifyAfterRide(c: Context, lat: Double?, lng: Double?, nowMs: Long = System.currentTimeMillis()) {
        val r = compute(lat, lng, Prefs.workSpot(c), Prefs.homeSpot(c)) ?: return
        Notifier.showReturn(c, r, nowMs)
    }

    /** 네이버지도 대중교통 길찾기 — 현위치 → 목적지. */
    fun naverUri(r: Result, t: Target): Uri = naverUri(r, t.spot)

    fun naverUri(r: Result, spot: ReturnCatalog.Spot): Uri {
        val f = { v: Double -> String.format(Locale.US, "%.5f", v) }
        val url = "https://map.naver.com/p/directions/${f(r.lng)},${f(r.lat)},%ED%98%84%EC%9C%84%EC%B9%98/" +
            "${f(spot.lng)},${f(spot.lat)},${Uri.encode(spot.name)}/-/transit"
        return Uri.parse(url)
    }

    /** 카카오맵 — 목적지 장소 열기(앱이 있으면 앱으로). */
    fun kakaoUri(t: Target): Uri = kakaoUri(t.spot)

    fun kakaoUri(spot: ReturnCatalog.Spot): Uri {
        val f = { v: Double -> String.format(Locale.US, "%.5f", v) }
        return Uri.parse("https://map.kakao.com/link/map/${Uri.encode(spot.name)},${f(spot.lat)},${f(spot.lng)}")
    }

    /** 카카오맵 앱 대중교통 길찾기 스킴(앱 미설치면 https 로 떨어진다). */
    fun kakaoAppUri(r: Result, t: Target): Uri = kakaoAppUri(r, t.spot)

    fun kakaoAppUri(r: Result, spot: ReturnCatalog.Spot): Uri {
        val f = { v: Double -> String.format(Locale.US, "%.5f", v) }
        return Uri.parse(
            "kakaomap://route?sp=${f(r.lat)},${f(r.lng)}&ep=${f(spot.lat)},${f(spot.lng)}&by=PUBLICTRANSIT"
        )
    }

    fun naverAppUri(r: Result, t: Target): Uri = naverAppUri(r, t.spot)

    fun naverAppUri(r: Result, spot: ReturnCatalog.Spot): Uri {
        val f = { v: Double -> String.format(Locale.US, "%.5f", v) }
        return Uri.parse(
            "nmap://route/public?slat=${f(r.lat)}&slng=${f(r.lng)}&sname=${Uri.encode("현위치")}" +
                "&dlat=${f(spot.lat)}&dlng=${f(spot.lng)}&dname=${Uri.encode(spot.name)}" +
                "&appname=com.aicallradar.app"
        )
    }

    /** 지도 앱 열기 — 앱 스킴을 먼저 시도하고, 없으면 웹으로. */
    fun openMaps(c: Context, intent: Intent, web: Uri) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            c.startActivity(intent)
        } catch (e: Exception) {
            try {
                c.startActivity(Intent(Intent.ACTION_VIEW, web).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e2: Exception) {
                // 지도 앱도 브라우저도 없으면 아무 것도 하지 않는다.
            }
        }
    }
}
