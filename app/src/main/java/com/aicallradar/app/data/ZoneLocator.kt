package com.aicallradar.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager

/** 마지막으로 알려진 위치만 읽는다(배터리 영향 없음). */
object ZoneLocator {

    fun lastLocation(c: Context): Pair<Double, Double>? {
        val fine = c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (fine != PackageManager.PERMISSION_GRANTED && coarse != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        val lm = c.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        var best: Location? = null
        for (provider in listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )) {
            try {
                val loc = lm.getLastKnownLocation(provider) ?: continue
                if (best == null || loc.time > best.time) best = loc
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
        }
        val found = best ?: return null
        return found.latitude to found.longitude
    }

    fun currentZone(c: Context): Zone? {
        val loc = lastLocation(c) ?: return null
        val near = ZoneCatalog.nearest(loc.first, loc.second) ?: return null
        return if (near.second <= 3000.0) near.first else null
    }
}
