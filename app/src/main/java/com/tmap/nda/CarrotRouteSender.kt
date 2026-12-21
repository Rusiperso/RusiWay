package com.tmap.nda

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket

/**
 * 2026-12-21 재억 지시: 콤마(Carrot)가 "경로를 받았다(CarrotRouteActive)"고 해야 자동 우회전 등을 하는데,
 * 우리 앱이 경로 좌표를 콤마로 안 보내고 있어서 항상 false였음.
 * 콤마 소스(carrot_man.py)의 TCP 7712 서버가 한 줄 JSON {"vrtx":[{"x":경도,"y":위도,"valid":true},...]} 를 받으면 경로 활성이 됨.
 * 콤마가 보내는 상태에 CarrotRouteActive 키가 있고 false일 때만(=Carrot 계열) 카카오 경로가 있으면 5초 간격으로 보냄.
 * #문제시 원복: UdpSenderService의 CarrotRouteSender.maybeSend 호출 한 줄 삭제
 */
object CarrotRouteSender {
    private const val PORT = 7712
    private const val MIN_INTERVAL_MS = 5_000L
    @Volatile private var lastTryAt = 0L
    @Volatile private var busy = false

    fun maybeSend(context: Context, ip: String?, json: JSONObject) {
        if (!json.has("CarrotRouteActive") || json.optBoolean("CarrotRouteActive", false)) return
        if (ip.isNullOrBlank() || ip == "-" || ip.contains(':')) return
        val coords = KakaoRouteDataRepository.routeCoordinates
        if (coords.size < 2 || !KakaoRouteDataRepository.isActive) return
        val now = System.currentTimeMillis()
        if (busy || now - lastTryAt < MIN_INTERVAL_MS) return
        lastTryAt = now
        busy = true
        Thread({
            try {
                val arr = JSONArray()
                for ((lon, lat) in coords) {
                    arr.put(JSONObject().put("x", lon).put("y", lat).put("valid", true))
                }
                val line = JSONObject().put("vrtx", arr).toString() + "\n"
                Socket().use { s ->
                    s.connect(InetSocketAddress(ip, PORT), 1500)
                    s.getOutputStream().apply { write(line.toByteArray(Charsets.UTF_8)); flush() }
                }
                NavLogger.d(context, "[콤마경로] 경로 ${coords.size}개 지점을 콤마($ip:$PORT)로 보냄 - 콤마 경로 활성이 꺼져 있어서")
            } catch (e: Exception) {
                NavLogger.dThrottled(context, "carrot_route_err", 30_000L, "[콤마경로] 보내기 실패: ${e.javaClass.simpleName} ${e.message}")
            } finally {
                busy = false
            }
        }, "CarrotRouteSender").apply { isDaemon = true }.start()
    }
}
