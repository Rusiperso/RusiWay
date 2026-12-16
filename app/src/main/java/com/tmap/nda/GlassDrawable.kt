package com.tmap.nda

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable

/**
 * 리퀴드 글라스(2026-12-15): 코드로 만드는 모든 창·버튼 배경을 같은 유리 모양으로 통일하는 도구.
 * GradientDrawable과 똑같이 쓰면 되고(setColor/cornerRadius/shape 그대로), 그 위에 자동으로
 *  1) 색 불투명도를 maxAlpha까지만 허용(뒤 지도가 비침)
 *  2) 위→아래로 옅어지는 빛 번짐
 *  3) 얇은 흰 테두리
 * 를 덧그림. 투명도를 바꾸려면 DEFAULT_MAX_ALPHA 한 줄만 고치면 됨. #문제시 원복
 */
class GlassDrawable(private val maxAlpha: Int = DEFAULT_MAX_ALPHA) : GradientDrawable() {
    companion object {
        /** 색의 최대 불투명도(0~255). 낮출수록 지도가 더 비침. */
        const val DEFAULT_MAX_ALPHA = 0xB8
    }

    private var shapeKind = RECTANGLE
    private val sheen = GradientDrawable(
        Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor("#3DFFFFFF"), Color.parseColor("#0AFFFFFF"))
    )
    private val rim = GradientDrawable().apply {
        setStroke(maxOf(1, Math.round(Resources.getSystem().displayMetrics.density)), Color.parseColor("#66FFFFFF"))
    }

    // 일부 기기(안드로이드 9)는 모서리를 안 정했을 때 getCornerRadii()가 튕김 → 직접 기억해 둠
    private var myRadii: FloatArray? = null

    override fun setCornerRadii(radii: FloatArray?) {
        super.setCornerRadii(radii)
        myRadii = radii?.clone()
    }

    override fun setCornerRadius(radius: Float) {
        super.setCornerRadius(radius)
        myRadii = null
    }

    override fun setShape(shape: Int) {
        super.setShape(shape)
        shapeKind = shape
    }

    override fun setColor(argb: Int) {
        val a = minOf(Color.alpha(argb), maxAlpha)
        super.setColor(Color.argb(a, Color.red(argb), Color.green(argb), Color.blue(argb)))
    }

    override fun draw(canvas: Canvas) {
        super.draw(canvas)
        val radii = myRadii
        for (g in arrayOf(sheen, rim)) {
            g.shape = shapeKind
            if (radii != null) g.cornerRadii = radii else g.cornerRadius = cornerRadius
            g.bounds = bounds
            g.draw(canvas)
        }
    }
}
