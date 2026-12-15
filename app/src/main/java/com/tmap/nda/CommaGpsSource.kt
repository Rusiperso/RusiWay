package com.tmap.nda

import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock

/**
 * 위치를 폰 GPS로 쓸지 콤마 GPS로 쓸지 고르는 옵션(2026-12-15 재억 요청).
 * 켜면 폰 위치가 들어올 때마다 그 자리를 콤마 위치로 바꿔 끼운다(콤마 위치가 2초 안에 받은 것일 때만).
 * 콤마 위치가 없거나 오래됐거나 부정확하면 자동으로 폰 위치 그대로 쓴다. #문제시 원복: 옵션을 끄면 됨
 */
object CommaGpsSource {
    const val PREF = "use_comma_gps"
    private const val MAX_AGE_MS = 2_000L
    private const val MAX_ACCURACY_M = 30.0

    @Volatile private var lastUsedComma: Boolean? = null

    fun enabled(ctx: Context): Boolean =
        ctx.getSharedPreferences("TmapNdaPrefs", Context.MODE_PRIVATE).getBoolean(PREF, false)

    /** 옵션이 켜져 있고 콤마 위치가 쓸 만하면 콤마 위치로 만든 Location, 아니면 phone 그대로. */
    fun resolve(ctx: Context, phone: Location): Location {
        if (phone.provider != LocationManager.GPS_PROVIDER) return phone
        if (!enabled(ctx)) return phone
        val g = OpenpilotStateRepository.ndaGpsState.value
        val now = SystemClock.elapsedRealtime()
        val usable = g != null && g.hasFix && g.receivedAtMs > 0 &&
            now - g.receivedAtMs <= MAX_AGE_MS &&
            (g.accuracy <= 0.0 || g.accuracy <= MAX_ACCURACY_M) &&
            g.latitude in 33.0..39.0 && g.longitude in 124.0..132.0
        if (usable != lastUsedComma) {
            lastUsedComma = usable
            try { NavLogger.d(ctx, if (usable) "[GPS출처] 콤마 GPS 사용 시작" else "[GPS출처] 콤마 GPS 없음/오래됨 - 폰 GPS로 복귀") } catch (_: Throwable) {}
        }
        if (!usable || g == null) return phone

        // 콤마가 보낸 뒤 폰에 도착하기까지 흐른 시간만큼 진행 방향으로 앞으로 옮김(위치가 뒤처져 보이지 않게)
        val ageSec = ((now - g.receivedAtMs) / 1000.0).coerceIn(0.0, MAX_AGE_MS / 1000.0)
        var lat = g.latitude
        var lon = g.longitude
        if (g.speed > 1.0 && ageSec > 0.05) {
            val d = g.speed * ageSec
            val rad = Math.toRadians(g.bearing)
            lat += d * Math.cos(rad) / 111_320.0
            lon += d * Math.sin(rad) / (111_320.0 * Math.cos(Math.toRadians(g.latitude)))
        }
        return Location(LocationManager.GPS_PROVIDER).apply {
            latitude = lat
            longitude = lon
            altitude = g.altitude
            speed = g.speed.toFloat()
            bearing = g.bearing.toFloat()
            accuracy = (if (g.accuracy > 0.0) g.accuracy else 5.0).toFloat()
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
    }
}
