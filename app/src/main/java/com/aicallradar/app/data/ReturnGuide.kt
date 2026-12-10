package com.aicallradar.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.aicallradar.app.Notifier
import java.util.Locale

/**
 * 복귀 안내 — 콜을 마친 자리에서 ① 가장 가까운 복귀 스팟 ② 영업 거점·서울 허브·퇴근 지역
 * ③ 근처 버스정류장·지하철역까지의 거리를 계산한다.
 *
 * - 이름·좌표는 [ReturnCatalog] (지도 데이터 OpenStreetMap) 실측값만 쓴다.
 * - 실시간 도착·막차·배차는 공공 API 키가 없어 지어내지 않는다. 숫자는 거리와 도보 환산(4.2km/h)뿐이고,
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
        val nearest: List<ReturnCatalog.Spot>,
        val nearestDistM: Int,
        val targets: List<Target>,
        val stops: List<Near>,
        val stations: List<Near>
    ) {
        val primary: Target? get() = targets.firstOrNull()
        val nearestStop: Near? get() = stops.firstOrNull()
        val nearestStation: Near? get() = stations.firstOrNull()

        /** 알림 한 줄: `복귀 동탄역 1.2km · 정류장 320m` */
        fun headline(): String {
            val n = nearest.firstOrNull() ?: return "복귀 스팟 없음"
            val sb = StringBuilder("복귀 ").append(n.name).append(' ').append(fmtM(nearestDistM))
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

    /** 좌표 하나로 복귀 안내를 계산한다. 좌표가 없으면 null. */
    fun compute(lat: Double?, lng: Double?, workKey: String?, homeKey: String?): Result? {
        if (lat == null || lng == null || lat.isNaN() || lng.isNaN()) return null
        if (lat == 0.0 && lng == 0.0) return null

        val spots = ReturnCatalog.spots
        val ranked = spots.map { it to distanceM(lat, lng, it.lat, it.lng) }.sortedBy { it.second }
        val work = ReturnCatalog.spot(workKey)
        val home = ReturnCatalog.spot(homeKey)
        val hubNear = ranked.firstOrNull { it.first.hub }?.first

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

        // 정류장·역 — 카탈로그(스팟 + 강남 레이더 존) 전부에서 가까운 순으로, 같은 이름은 한 번만.
        val stops = LinkedHashMap<String, Near>()
        val stations = LinkedHashMap<String, Near>()
        val anchors = ReturnCatalog.anchors
            .map { it to distanceM(lat, lng, it.lat, it.lng) }
            .sortedBy { it.second }
            .take(3)
        for ((anchor, _) in anchors) {
            for (p in anchor.stops) {
                if (stops.containsKey(p.name)) continue
                val d = distanceM(lat, lng, p.lat, p.lng)
                if (d > NEAR_RADIUS_M) continue
                stops[p.name] = Near(p.name, p.lat, p.lng, d.toInt(), walkMin(d), anchor.name)
            }
            for (p in anchor.stations) {
                if (stations.containsKey(p.name)) continue
                val d = distanceM(lat, lng, p.lat, p.lng)
                if (d > NEAR_RADIUS_M) continue
                stations[p.name] = Near(p.name, p.lat, p.lng, d.toInt(), walkMin(d), anchor.name)
            }
        }
        val stopList = stops.values.sortedBy { it.distM }.take(3)
        val stationList = stations.values.sortedBy { it.distM }.take(3)

        return Result(
            lat = lat, lng = lng,
            nearest = ranked.take(2).map { it.first },
            nearestDistM = ranked.firstOrNull()?.second?.toInt() ?: 0,
            targets = targets,
            stops = stopList,
            stations = stationList
        )
    }

    /** 운행 완료 뒤 알림 — 가장 가까운 복귀 스팟 + 근처 정류장/역. */
    fun notifyAfterRide(c: Context, lat: Double?, lng: Double?, nowMs: Long = System.currentTimeMillis()) {
        val r = compute(lat, lng, Prefs.workSpot(c), Prefs.homeSpot(c)) ?: return
        Notifier.showReturn(c, r, nowMs)
    }

    /** 네이버지도 대중교통 길찾기 — 현위치 → 목적지. */
    fun naverUri(r: Result, t: Target): Uri {
        val f = { v: Double -> String.format(Locale.US, "%.5f", v) }
        val url = "https://map.naver.com/p/directions/${f(r.lng)},${f(r.lat)},%ED%98%84%EC%9C%84%EC%B9%98/" +
            "${f(t.spot.lng)},${f(t.spot.lat)},${Uri.encode(t.spot.name)}/-/transit"
        return Uri.parse(url)
    }

    /** 카카오맵 — 목적지 장소 열기(앱이 있으면 앱으로). */
    fun kakaoUri(t: Target): Uri {
        val f = { v: Double -> String.format(Locale.US, "%.5f", v) }
        return Uri.parse("https://map.kakao.com/link/map/${Uri.encode(t.spot.name)},${f(t.spot.lat)},${f(t.spot.lng)}")
    }

    /** 카카오맵 앱 대중교통 길찾기 스킴(앱 미설치면 https 로 떨어진다). */
    fun kakaoAppUri(r: Result, t: Target): Uri {
        val f = { v: Double -> String.format(Locale.US, "%.5f", v) }
        return Uri.parse(
            "kakaomap://route?sp=${f(r.lat)},${f(r.lng)}&ep=${f(t.spot.lat)},${f(t.spot.lng)}&by=PUBLICTRANSIT"
        )
    }

    fun naverAppUri(r: Result, t: Target): Uri {
        val f = { v: Double -> String.format(Locale.US, "%.5f", v) }
        return Uri.parse(
            "nmap://route/public?slat=${f(r.lat)}&slng=${f(r.lng)}&sname=${Uri.encode("현위치")}" +
                "&dlat=${f(t.spot.lat)}&dlng=${f(t.spot.lng)}&dname=${Uri.encode(t.spot.name)}" +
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
