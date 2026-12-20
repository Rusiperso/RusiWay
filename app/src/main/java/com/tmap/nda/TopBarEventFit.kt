package com.tmap.nda

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView

/**
 * 상단바 맨 끝 이벤트 칩("과속" 등)이 뜰 때 줄이 화면 폭을 넘치면, 집 → 회사 → 메뉴 순으로 필요한 만큼만 잠시 숨기고
 * 이벤트가 사라지면 바로 되돌린다(2026-12-15 재억 지시, 리허설 폰에서 칩이 잘림). 폭이 넉넉하면 아무것도 안 숨긴다.
 * 티맵·카카오·네이버 화면이 같은 id를 쓰므로 한 곳에서 처리. #문제시 원복: 각 화면의 TopBarEventFit.install 호출 제거
 */
object TopBarEventFit {
    private const val OURS = 0x7f0f0000 // setTag용 키(리소스 id 아님, 이 앱에서 안 겹치는 값)

    fun install(activity: Activity) {
        try {
            val scroll = activity.findViewById<HorizontalScrollView>(R.id.llTopBarRow) ?: return
            val row = scroll.getChildAt(0) as? ViewGroup ?: return
            val tv = activity.findViewById<View>(R.id.tvTopBarEvent)
            val iv = activity.findViewById<View>(R.id.ivTopBarEvent)
            val candidates = listOfNotNull(
                activity.findViewById<View>(R.id.btnHomeQuickSlot),
                activity.findViewById<View>(R.id.btnWorkQuickSlot),
                // 12/20: 재억 지시 - 집·회사를 숨겨도 안전정보 칩이 잘리면 메뉴(≡)도 숨김(맨 마지막 순서). 12/16엔 빼뒀었음. #문제시 원복: 이 줄 제거
                activity.findViewById<View>(R.id.btnMoreMenu)
            )
            if (tv == null || candidates.isEmpty()) return
            var pending = false
            val run = Runnable {
                pending = false
                try { fit(scroll, row, listOfNotNull(tv, iv), candidates) } catch (_: Throwable) {}
            }
            val trigger = View.OnLayoutChangeListener { _, l, t, r, b, ol, ot, orr, ob ->
                if ((r - l) != (orr - ol) || (b - t) != (ob - ot)) {
                    if (!pending) { pending = true; scroll.post(run) }
                }
            }
            tv.addOnLayoutChangeListener(trigger)
            iv?.addOnLayoutChangeListener(trigger)
            scroll.addOnLayoutChangeListener(trigger)
            // 12/17: 이벤트가 사라지면 그 칸이 GONE이라 레이아웃 변화 알림이 안 와서, 숨긴 집/회사가 영영 안 돌아왔음.
            // 화면 어디서든 레이아웃이 바뀔 때 "이벤트 없는데 우리가 숨긴 칸이 있으면" 복귀시키도록 추가. #문제시 원복: 이 블록 제거
            scroll.viewTreeObserver.addOnGlobalLayoutListener {
                val eventShown = tv.visibility == View.VISIBLE || iv?.visibility == View.VISIBLE
                val hasHidden = candidates.any { it.getTag(OURS) == true }
                // 12/18: post로 한 프레임 늦게 복귀하면 버튼이 툭 튀므로, 그리기 전에 바로 복귀 + 부드럽게 나타나게
                if (!eventShown && hasHidden) { try { fit(scroll, row, listOfNotNull(tv, iv), candidates) } catch (_: Throwable) {} }
            }
        } catch (_: Throwable) {}
    }

    private fun label(v: View): String =
        (v as? android.widget.TextView)?.text?.toString()
            ?: ((v as? ViewGroup)?.let { g -> (0 until g.childCount).map { g.getChildAt(it) }.filterIsInstance<android.widget.TextView>().firstOrNull()?.text?.toString() })
            ?: v.contentDescription?.toString() ?: "?"

    /** 12/19 보이는 칸은 실제 그려진 폭(+여백)을 우선 사용. 측정값이 실제보다 작게 나와(66px 칸이 30으로) 숨겨야 할 때 안 숨겼음. */
    private fun realWidth(v: View): Int {
        if (v.visibility == View.VISIBLE && v.width > 0) {
            val lp = v.layoutParams as? ViewGroup.MarginLayoutParams
            return maxOf(v.width + (lp?.marginStart ?: 0) + (lp?.marginEnd ?: 0), widthOf(v))
        }
        return widthOf(v)
    }

    private fun widthOf(v: View): Int {
        v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val lp = v.layoutParams as? ViewGroup.MarginLayoutParams
        return v.measuredWidth + (lp?.marginStart ?: 0) + (lp?.marginEnd ?: 0)
    }

    private fun fit(scroll: HorizontalScrollView, row: ViewGroup, event: List<View>, candidates: List<View>) {
        val avail = scroll.width - scroll.paddingLeft - scroll.paddingRight
        if (avail <= 0) return
        val eventShown = event.any { it.visibility == View.VISIBLE }
        val hideSet = HashSet<View>()
        if (eventShown) {
            // 지금 보이는 칸 + 우리가 숨겨 둔 칸이 모두 보인다고 칠 때의 전체 폭
            var need = row.paddingLeft + row.paddingRight
            for (i in 0 until row.childCount) {
                val c = row.getChildAt(i)
                val counts = c.visibility != View.GONE || c.getTag(OURS) == true
                if (counts) need += realWidth(c)
            }
            for (c in candidates) {
                if (need <= avail) break
                val counts = c.visibility != View.GONE || c.getTag(OURS) == true
                if (!counts) continue
                hideSet.add(c)
                need -= realWidth(c)
            }
        }
        for (c in candidates) {
            val ours = c.getTag(OURS) == true
            if (c in hideSet) {
                if (c.visibility == View.VISIBLE) {
                    c.visibility = View.GONE; c.setTag(OURS, true)
                    ActionLog.info("숨김", "상단바 칸", "안전정보 칩이 떠서 '${label(c)}' 숨김 (줄폭 부족, 가용=${avail}px)")
                }
            } else if (ours) {
                c.setTag(OURS, null)
                ActionLog.info("복귀", "상단바 칸", "안전정보 칩이 사라져 '${label(c)}' 되돌림")
                c.alpha = 0f
                c.visibility = View.VISIBLE
                c.animate().alpha(1f).setDuration(180).start()
            }
        }
    }
}
