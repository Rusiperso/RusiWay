package com.tmap.nda

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast

/**
 * 터치잠금(2026-12-15 재억 요청): 화면의 🔒 버튼을 누르면 화면 터치를 전부 막고, 아래 🔓 버튼을 길게 눌러야 풀린다.
 * 화면 레이아웃 파일은 건드리지 않고, 각 화면(티맵/카카오/네이버) 시작 때 attach()로 코드에서 덧붙인다.
 * 잠금 상태는 화면을 오가도 유지된다. #문제시 원복: 각 화면의 TouchLock.attach 호출 제거
 */
object TouchLock {
    const val PREF_SHOW = "show_touch_lock_button"
    private const val TAG_BTN = "touch_lock_btn"
    private const val TAG_OVERLAY = "touch_lock_overlay"

    @Volatile var locked = false

    fun attach(activity: Activity) {
        try {
            // 폰 본 화면에서만 붙임(차량·엔미러 등 다른 화면에 띄워진 앱 화면에는 안 붙임). 2026-12-15 재억 질문. #문제시 원복: 이 두 줄 제거
            @Suppress("DEPRECATION")
            if (activity.windowManager.defaultDisplay.displayId != android.view.Display.DEFAULT_DISPLAY) return
            val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
            if (root.findViewWithTag<View>(TAG_OVERLAY) != null) { sync(root); return }
            val ctx: Context = activity
            val dp = ctx.resources.displayMetrics.density

            // 🔒 잠그기 버튼: 오른쪽 가장자리, 세로 가운데 조금 위
            val lockBtn = TextView(ctx).apply {
                tag = TAG_BTN
                text = "🔒"
                textSize = 20f
                gravity = Gravity.CENTER
                background = com.tmap.nda.GlassDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#99000000")) }
                alpha = 0.85f
                setOnClickListener {
                    locked = true
                    sync(root)
                    com.tmap.nda.GlassToast.makeText(ctx, "터치 잠금 (아래 🔓를 길게 누르면 풀려요)", Toast.LENGTH_SHORT).show()
                }
            }
            val size = (46 * dp).toInt()
            root.addView(lockBtn, FrameLayout.LayoutParams(size, size, Gravity.END or Gravity.CENTER_VERTICAL).apply {
                marginEnd = (8 * dp).toInt()
                bottomMargin = (80 * dp).toInt()
            })

            // 잠금 덮개: 모든 터치를 먹고, 아래 가운데에 길게 눌러 푸는 버튼만 둔다
            val overlay = FrameLayout(ctx).apply {
                tag = TAG_OVERLAY
                setBackgroundColor(Color.parseColor("#12000000"))
                isClickable = true
                isFocusable = true
                setOnTouchListener { _, _ -> true }
                visibility = View.GONE
            }
            val unlockBtn = TextView(ctx).apply {
                text = "🔓  길게 눌러 잠금 해제"
                textSize = 16f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding((22 * dp).toInt(), (14 * dp).toInt(), (22 * dp).toInt(), (14 * dp).toInt())
                background = com.tmap.nda.GlassDrawable().apply { cornerRadius = 40 * dp; setColor(Color.parseColor("#CC000000")) }
                setOnLongClickListener {
                    locked = false
                    sync(root)
                    com.tmap.nda.GlassToast.makeText(ctx, "터치 잠금 해제", Toast.LENGTH_SHORT).show()
                    true
                }
            }
            overlay.addView(unlockBtn, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply { bottomMargin = (36 * dp).toInt() })
            root.addView(overlay, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            ))
            sync(root)
        } catch (e: Throwable) {
            try { NavLogger.e(activity, "[터치잠금] 붙이기 실패: ${e.message}") } catch (_: Throwable) {}
        }
    }

    /** 설정 스위치·잠금 상태에 맞춰 버튼/덮개 표시를 다시 맞춘다. */
    fun sync(root: ViewGroup) {
        val show = root.context.getSharedPreferences("TmapNdaPrefs", Context.MODE_PRIVATE).getBoolean(PREF_SHOW, true)
        root.findViewWithTag<View>(TAG_BTN)?.apply {
            visibility = if (show && !locked) View.VISIBLE else View.GONE
            bringToFront()
        }
        // 설정에서 버튼을 껐는데 잠겨 있으면 풀어준다(풀 방법이 없어지므로)
        if (!show && locked) locked = false
        root.findViewWithTag<View>(TAG_OVERLAY)?.apply {
            visibility = if (locked) View.VISIBLE else View.GONE
            bringToFront()
        }
    }
}
