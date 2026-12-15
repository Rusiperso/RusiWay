package com.tmap.nda

import android.content.Context

/**
 * 규정속도 가산 옵션(2026-12-15 재억 요청): 콤마로 보내는 도로 규정속도를 0~50%(5%씩) 올려서 보낸다.
 * "규정속도 맞춤" 스위치를 켠 경우에만 적용하고, 가산 0%면 규정속도 그대로. 카메라 제한속도·화면 표시·과속 경고음 기준은 그대로 두고, 콤마로 나가는 값에만 적용한다.
 * 콤마(당근파일럿)의 "도로제한속도맞춤"이 켜져 있어야 이 값을 따라간다. #문제시 원복: 이 파일 + 호출 두 줄 제거
 */
object RoadLimitBoost {
    const val PREF = "road_limit_boost_pct"
    const val PREF_ON = "road_limit_follow_on"   // 규정속도 맞춤 스위치(꺼짐이면 값을 그대로 보냄)
    const val STEP = 5
    const val MIN = 0
    const val MAX = 50

    fun pct(ctx: Context): Int =
        ctx.getSharedPreferences("TmapNdaPrefs", Context.MODE_PRIVATE).getInt(PREF, 0)

    fun on(ctx: Context): Boolean =
        ctx.getSharedPreferences("TmapNdaPrefs", Context.MODE_PRIVATE).getBoolean(PREF_ON, false)

    fun apply(ctx: Context, limit: Int): Int {
        if (limit <= 0 || !on(ctx)) return limit
        val p = pct(ctx)
        if (p <= 0) return limit
        return Math.round(limit * (1f + p / 100f))
    }
}
