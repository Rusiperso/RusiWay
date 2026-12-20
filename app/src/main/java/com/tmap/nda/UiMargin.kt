package com.tmap.nda

import android.content.Context
import android.view.View

/**
 * 12/19 왼쪽 여백: 차량 사이드바처럼 앱 화면 왼쪽을 덮는 폭(px)을 직접 지정한다.
 * 이 값보다 왼쪽으로는 화면 전체 여백, 상단바, 아이콘 칸, 미니 플레이어가 못 들어간다. #문제시 원복
 */
object UiMargin {
    const val PREF_KEY = "ui_left_margin_px"
    fun left(context: Context): Int =
        context.getSharedPreferences("TmapNdaPrefs", Context.MODE_PRIVATE).getInt(PREF_KEY, 0).coerceAtLeast(0)

    /** 시스템이 알려준 왼쪽 여백과 설정값 중 큰 쪽. */
    fun effectiveLeft(context: Context, systemLeft: Int): Int = maxOf(systemLeft, left(context))

    /**
     * 왼쪽 여백 때문에 root에 준 패딩 칸이 검은 띠로 남지 않게, 지도(뷰)를 그 칸까지 넓힌다.
     * 버튼·상단바는 그대로 여백 안쪽에 있고 지도만 화면 끝까지 깔린다. #문제시 원복
     */
    fun extendMapUnderMargin(root: View, mapView: View?, extra: Int) {
        (root as? android.view.ViewGroup)?.clipToPadding = false
        var v: View? = mapView ?: return
        // 지도가 root의 직접 자식이 아니면 root 바로 아래 가지를 넓힘
        while (v != null && v.parent !== root) v = v.parent as? View
        val lp = v?.layoutParams as? android.view.ViewGroup.MarginLayoutParams ?: return
        val want = -extra.coerceAtLeast(0)
        if (lp.leftMargin != want) { lp.leftMargin = want; lp.marginStart = want; v.layoutParams = lp }
    }

    /** 부모 안에서 이 뷰가 갈 수 있는 가장 왼쪽 x. */
    fun minX(context: Context, parent: View?): Float = maxOf(left(context), parent?.paddingLeft ?: 0).toFloat()
}
