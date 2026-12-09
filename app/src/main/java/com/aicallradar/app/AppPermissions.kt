package com.aicallradar.app

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * 필수 권한 4종(접근성·위치·다른 앱 위에 표시·알림)의 상태와 설정 이동을 한 곳에서 다룬다.
 * 메인 화면의 얇은 안내 배너와 ⚙️ 설정 화면이 같은 판정을 쓴다.
 */
object AppPermissions {

    const val REQ_LOCATION = 10
    const val REQ_NOTIFICATION = 11

    fun accessibility(c: Context): Boolean {
        val enabled = Settings.Secure.getString(
            c.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.contains(c.packageName) && enabled.contains("CallAccessibilityService")
    }

    fun location(c: Context): Boolean =
        c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun overlay(c: Context): Boolean = Settings.canDrawOverlays(c)

    fun notification(c: Context): Boolean {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return nm.areNotificationsEnabled()
    }

    /** 꺼져 있는 권한 이름만(화면 표시용). */
    fun missingLabels(c: Context): List<String> {
        val out = ArrayList<String>(4)
        if (!accessibility(c)) out.add("접근성")
        if (!location(c)) out.add("위치")
        if (!overlay(c)) out.add("다른 앱 위에 표시")
        if (!notification(c)) out.add("알림")
        return out
    }

    fun allGranted(c: Context): Boolean = missingLabels(c).isEmpty()

    fun openAccessibility(a: Activity) {
        try {
            a.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (e: Exception) {
            toast(a, "접근성 설정을 열 수 없습니다")
        }
    }

    fun openOverlay(a: Activity) {
        try {
            a.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + a.packageName)
                )
            )
        } catch (e: Exception) {
            toast(a, "설정 화면을 열 수 없습니다")
        }
    }

    fun openNotification(a: Activity) {
        try {
            a.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, a.packageName)
            )
        } catch (e: Exception) {
            toast(a, "알림 설정을 열 수 없습니다")
        }
    }

    fun requestLocation(a: Activity) {
        a.requestPermissions(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ),
            REQ_LOCATION
        )
    }

    fun requestNotification(a: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            a.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATION)
        } else {
            openNotification(a)
        }
    }

    private fun toast(a: Activity, message: String) {
        android.widget.Toast.makeText(a, message, android.widget.Toast.LENGTH_SHORT).show()
    }
}
