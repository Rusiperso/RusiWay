package com.tmap.nda

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import java.util.WeakHashMap

/**
 * 리퀴드 글라스(2026-12-15): 시스템 토스트는 모양을 못 바꾸므로(안드로이드 11부터 막힘),
 * 화면(액티비티) 위에 유리 안내문을 직접 띄움. Toast.makeText(...).show()와 똑같이 쓰면 됨.
 * 화면이 없는 곳(서비스 등)에서 부르면 예전처럼 시스템 토스트로 보여줌. #문제시 원복
 */
object GlassToast {
    class T(private val ctx: Context, private val text: CharSequence, private val duration: Int) {
        fun show() {
            val run = Runnable { showNow(ctx, text, duration) }
            if (Looper.myLooper() == Looper.getMainLooper()) run.run() else Handler(Looper.getMainLooper()).post(run)
        }
        // 기존 코드 중 setGravity/setDuration 등을 부르는 곳이 있어도 깨지지 않게 받아만 둠
        fun setGravity(gravity: Int, x: Int, y: Int): T = this
    }

    @JvmStatic fun makeText(ctx: Context, text: CharSequence, duration: Int): T = T(ctx, text, duration)
    @JvmStatic fun makeText(ctx: Context, resId: Int, duration: Int): T = T(ctx, ctx.getString(resId), duration)

    private val current = WeakHashMap<Activity, View>()
    private val handler = Handler(Looper.getMainLooper())

    private fun findActivity(c: Context): Activity? {
        var x: Context? = c
        while (x is ContextWrapper) {
            if (x is Activity) return x
            x = x.baseContext
        }
        return null
    }

    private fun showNow(ctx: Context, text: CharSequence, duration: Int) {
        val act = findActivity(ctx)
        if (act == null || act.isFinishing || act.isDestroyed) {
            Toast.makeText(ctx.applicationContext, text, duration).show()
            return
        }
        val root = act.findViewById<ViewGroup>(android.R.id.content) ?: run {
            Toast.makeText(ctx.applicationContext, text, duration).show()
            return
        }
        current.remove(act)?.let { old -> (old.parent as? ViewGroup)?.removeView(old) }
        val d = act.resources.displayMetrics.density
        val tv = TextView(act).apply {
            this.text = text
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setShadowLayer(4f * d, 0f, 0f, Color.BLACK)
            setPadding((20 * d).toInt(), (11 * d).toInt(), (20 * d).toInt(), (11 * d).toInt())
            maxWidth = (root.resources.displayMetrics.widthPixels * 0.8f).toInt()
            background = GlassDrawable().apply {
                setColor(Color.parseColor(PopupCard.GLASS_BASE))
                cornerRadius = 22 * d
            }
            elevation = 80 * d
            alpha = 0f
            isClickable = false
        }
        root.addView(tv, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = (72 * d).toInt() })
        current[act] = tv
        tv.animate().alpha(1f).setDuration(160).start()
        val hold = if (duration == Toast.LENGTH_LONG) 3500L else 2000L
        handler.postDelayed({
            tv.animate().alpha(0f).setDuration(220).withEndAction {
                (tv.parent as? ViewGroup)?.removeView(tv)
                if (current[act] === tv) current.remove(act)
            }.start()
        }, hold)
    }
}
