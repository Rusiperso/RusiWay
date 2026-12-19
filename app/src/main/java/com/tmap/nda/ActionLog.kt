package com.tmap.nda

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ActionMode
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.SearchEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.TextView
import java.util.WeakHashMap

/**
 * 12/19 앱 전체 "이력" 로그. 모든 줄이 `[이력] 종류 | 기능 | 내용 | 화면=…` 모양이라
 * NAS 로그에서 `[이력] 실패`, `[이력] 어긋남`, `[이력] 반응없음` 으로 문제만 모아 볼 수 있다.
 *
 * 종류: 시도 / 성공 / 실패 / 어긋남(됐다는데 실제 결과가 다름) / 반응없음 / 터치 / 화면
 * 동작을 바꾸지 않고 기록만 한다. #문제시 원복(이 파일 + TmapNdaApp 연결 한 줄)
 */
object ActionLog {
    @Volatile private var topScreen: String = "-"
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var lastTouchAt = 0L
    @Volatile private var lastTouchDesc = ""

    private fun ctx(): Context? = NavLogger.appContext

    fun screen(): String = topScreen

    private fun line(kind: String, feature: String, detail: String) {
        val msg = "[이력] $kind | $feature" + (if (detail.isNotEmpty()) " | $detail" else "") + " | 화면=$topScreen"
        val c = ctx()
        if (c != null) NavLogger.d(c, msg) else NavLogger.d(msg)
    }

    fun attempt(feature: String, detail: String = "") = line("시도", feature, detail)
    fun ok(feature: String, detail: String = "") = line("성공", feature, detail)
    fun fail(feature: String, reason: String) = line("실패", feature, "이유=$reason")
    fun mismatch(feature: String, detail: String) = line("어긋남", feature, detail)
    fun noResponse(feature: String, detail: String = "") = line("반응없음", feature, detail)
    fun info(kind: String, feature: String, detail: String = "") = line(kind, feature, detail)

    /** 시도 뒤 [ms] 안에 결과가 안 오면 반응없음으로 남기는 감시. 결과가 오면 done()을 부른다. */
    class Watch internal constructor(private val feature: String, private val runnable: Runnable) {
        fun done() { Handler(Looper.getMainLooper()).removeCallbacks(runnable) }
    }

    fun attemptWatched(feature: String, detail: String = "", ms: Long = 3000L): Watch {
        attempt(feature, detail)
        val r = Runnable { noResponse(feature, "시도 후 ${ms}ms 지나도 결과 없음") }
        main.postDelayed(r, ms)
        return Watch(feature, r)
    }

    // ------------------------------------------------------------------ 앱 연결

    fun install(app: Application) {
        main.postDelayed(object : Runnable {
            override fun run() { try { poll() } catch (_: Throwable) { }; main.postDelayed(this, 500L) }
        }, 2000L)
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, s: Bundle?) {
                topScreen = a.javaClass.simpleName
                born[a] = SystemClock.uptimeMillis()
                wrapWindow(a)
                line("화면", "열림", "복원=${s != null} ${envOf(a)}")
                watchSize(a)
            }
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityResumed(a: Activity) {
                topScreen = a.javaClass.simpleName
                resumedActs[a] = true
                line("화면", "앞으로", envOf(a))
            }
            override fun onActivityPaused(a: Activity) { resumedActs.remove(a); line("화면", "뒤로", a.javaClass.simpleName) }
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, o: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {
                line("화면", "닫힘", "${a.javaClass.simpleName} 종료중=${a.isFinishing} 설정변경=${a.isChangingConfigurations}")
                sizes.remove(a); born.remove(a); seen.remove(a)
            }
        })
    }

    private fun envOf(a: Activity): String {
        val c = a.resources.configuration
        val ori = if (c.orientation == Configuration.ORIENTATION_LANDSCAPE) "가로" else "세로"
        return "창dp=${c.screenWidthDp}x${c.screenHeightDp} $ori"
    }

    private val sizes = WeakHashMap<Activity, String>()
    private val born = WeakHashMap<Activity, Long>()
    private val resumedActs = WeakHashMap<Activity, Boolean>()

    // ---------------------------------------------------------------- 창·팝업·안전정보 감시
    private class Seen(val desc: String, val at: Long)
    private val seen = WeakHashMap<Activity, MutableMap<View, Seen>>()
    private class Watched(val name: String, val view: java.lang.ref.WeakReference<View>, val text: (View) -> String) { var shown = false; var at = 0L }
    private val watches = ArrayList<Watched>()
    private var dialogViews: Map<View, Seen> = emptyMap()
    private var dialogBase = false

    /** 화면에 나타났다 사라지는 고정 뷰(안전정보 등)를 이름을 붙여 감시한다. */
    fun watch(name: String, v: View?, text: (View) -> String = { describeAll(it) }) {
        if (v == null) return
        synchronized(watches) {
            watches.removeAll { it.name == name }
            watches.add(Watched(name, java.lang.ref.WeakReference(v), text))
        }
    }

    private fun cause(): String {
        val ago = SystemClock.uptimeMillis() - lastTouchAt
        return if (ago in 0..800) "터치로 닫힘(대상=$lastTouchDesc)" else "저절로 사라짐"
    }

    private fun poll() {
        val now = SystemClock.uptimeMillis()
        // 1) 이름 붙인 고정 뷰
        synchronized(watches) {
            val it = watches.iterator()
            while (it.hasNext()) {
                val w = it.next()
                val v = w.view.get()
                if (v == null) { it.remove(); continue }
                val sh = v.isShown && v.width > 0
                if (sh && !w.shown) { w.shown = true; w.at = now; line("창", "${w.name} 나타남", "내용=${w.text(v)}") }
                else if (!sh && w.shown) { w.shown = false; line("창", "${w.name} 사라짐", "표시=${now - w.at}ms ${cause()}") }
            }
        }
        // 2) 액티비티 안에 새로 얹힌 팝업·토스트·시트
        val top = resumedActs.keys.toList()
        for (a in top) {
            val content = a.findViewById<ViewGroup>(android.R.id.content) ?: continue
            val map = seen.getOrPut(a) { WeakHashMap() }
            val first = born[a] ?: 0L
            val current = ArrayList<View>()
            fun scan(g: ViewGroup) { for (i in 0 until g.childCount) current.add(g.getChildAt(i)) }
            scan(content)
            (content.getChildAt(0) as? ViewGroup)?.let { scan(it) }
            val baseline = now - first < 4000L && map.isEmpty()
            for (v in current) {
                if (map.containsKey(v)) continue
                if (v.javaClass.simpleName.let { it.contains("Surface") || it.contains("MapView") }) { map[v] = Seen("", now); continue }
                val vis = v.visibility == View.VISIBLE && v.width > 0
                if (baseline) { map[v] = Seen("", -1L); continue }
                if (!vis) continue
                val d = describeAll(v)
                if (d.isEmpty() && v.width * v.height < 4000) continue
                map[v] = Seen(d, now)
                if (d.isNotEmpty()) line("창", "뜸", "종류=${v.javaClass.simpleName} 내용=$d")
            }
            val gone = map.entries.firstOrNull { e -> e.value.at > 0 && (e.key.parent == null || !e.key.isShown) }
            if (gone != null) {
                if (gone.value.desc.isNotEmpty()) line("창", "사라짐", "내용=${gone.value.desc} 표시=${now - gone.value.at}ms ${cause()}")
                map.remove(gone.key)
            }
        }
        // 3) 다이얼로그 창(별도 창)
        try {
            val cls = Class.forName("android.view.WindowManagerGlobal")
            val inst = cls.getMethod("getInstance").invoke(null)
            val f = cls.getDeclaredField("mViews"); f.isAccessible = true
            @Suppress("UNCHECKED_CAST") val views = f.get(inst) as List<View>
            val decorSet = resumedActs.keys.mapNotNull { it.window?.decorView }.toSet()
            val cur = HashMap<View, Seen>()
            for (v in views.toList()) {
                if (v in decorSet) continue
                if (v.javaClass.name.contains("Decor").not() && v.javaClass.name.contains("Overlay").not() && v.javaClass.name.contains("PopupDecor").not()) continue
                val old = dialogViews[v]
                cur[v] = old ?: Seen(describeAll(v).ifEmpty { v.javaClass.simpleName }, now)
            }
            if (dialogBase) {
                for ((v, sn) in cur) if (!dialogViews.containsKey(v) && sn.desc.isNotEmpty()) line("창", "다이얼로그 뜸", "내용=${sn.desc}")
                for ((v, sn) in dialogViews) if (!cur.containsKey(v)) line("창", "다이얼로그 닫힘", "내용=${sn.desc} 표시=${now - sn.at}ms ${cause()}")
            }
            dialogViews = cur
            dialogBase = true
        } catch (_: Throwable) { }
    }

    private fun describeAll(v: View): String {
        val sb = StringBuilder()
        fun walk(x: View, depth: Int) {
            if (sb.length > 70 || depth > 6 || x.visibility != View.VISIBLE) return
            if (x is EditText) { sb.append("[입력창] "); return }
            if (x is TextView && x.text.isNotBlank()) sb.append(x.text.toString().trim().replace('\n', ' ').take(24)).append(" / ")
            if (x is ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i), depth + 1)
        }
        walk(v, 0)
        return sb.toString().trim().trimEnd('/').trim().take(80)
    }

    private fun watchSize(a: Activity) {
        val decor = a.window?.decorView ?: return
        decor.addOnLayoutChangeListener { v, l, t, r, b, ol, ot, or2, ob ->
            if (r - l != or2 - ol || b - t != ob - ot) {
                val s = "${r - l}x${b - t}px"
                if (sizes[a] != s) {
                    val old = sizes[a]
                    sizes[a] = s
                    line("화면", "크기변경", "${a.javaClass.simpleName} ${old ?: "-"} -> $s ${envOf(a)}")
                }
            }
        }
    }

    // ------------------------------------------------------------------ 터치

    private fun wrapWindow(a: Activity) {
        val w = a.window ?: return
        val orig = w.callback ?: return
        if (orig is TouchLogCallback) return
        w.callback = TouchLogCallback(orig, a)
    }

    private class TouchLogCallback(private val d: Window.Callback, private val act: Activity) : Window.Callback {
        private var downT = 0L
        private var downX = 0f
        private var downY = 0f
        private var downDesc = ""
        private var downView: View? = null
        private var downChecked: Boolean? = null
        private var moved = false
        private var downHandled = true
        private val slop = 24f * act.resources.displayMetrics.density / 2f

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            try { before(ev) } catch (_: Throwable) { }
            val r = d.dispatchTouchEvent(ev)
            try { after(ev, r) } catch (_: Throwable) { }
            return r
        }

        private fun before(ev: MotionEvent) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downT = SystemClock.uptimeMillis()
                    downX = ev.rawX; downY = ev.rawY
                    moved = false
                    val v = hit(act.window.decorView, ev.rawX.toInt(), ev.rawY.toInt())
                    downView = v
                    downDesc = describe(v)
                    downChecked = (v as? CompoundButton)?.isChecked
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!moved && Math.hypot((ev.rawX - downX).toDouble(), (ev.rawY - downY).toDouble()) > slop) moved = true
                }
            }
        }

        private fun after(ev: MotionEvent, handled: Boolean) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downHandled = handled
                    line("터치", "누름", "대상=$downDesc 좌표=${ev.rawX.toInt()},${ev.rawY.toInt()}" + if (!handled) " (받는 곳 없음)" else "")
                }
                MotionEvent.ACTION_UP -> {
                    lastTouchAt = SystemClock.uptimeMillis(); lastTouchDesc = downDesc
                    val held = SystemClock.uptimeMillis() - downT
                    if (moved) {
                        line("터치", "끌기끝", "대상=$downDesc ${downX.toInt()},${downY.toInt()} -> ${ev.rawX.toInt()},${ev.rawY.toInt()} 시간=${held}ms")
                    } else if (held >= 600) {
                        line("터치", "길게누름", "대상=$downDesc 시간=${held}ms")
                    }
                    if (!downHandled && !moved) noResponse("터치", "대상=$downDesc 아무도 터치를 받지 않음")
                    val v = downView
                    val before = downChecked
                    if (v is CompoundButton && before != null && !moved) {
                        main.postDelayed({
                            val now = v.isChecked
                            if (now != before) line("성공", "스위치", "이름=$downDesc ${if (before) "켬" else "끔"}->${if (now) "켬" else "끔"}")
                            else if (v.isEnabled) mismatch("스위치", "이름=$downDesc 눌렀는데 상태 그대로(${if (now) "켬" else "끔"})")
                            else noResponse("스위치", "이름=$downDesc 비활성 상태")
                        }, 250L)
                    }
                }
                MotionEvent.ACTION_CANCEL -> line("터치", "취소", "대상=$downDesc")
            }
        }

        override fun dispatchKeyEvent(e: KeyEvent) = d.dispatchKeyEvent(e)
        override fun dispatchKeyShortcutEvent(e: KeyEvent) = d.dispatchKeyShortcutEvent(e)
        override fun dispatchTrackballEvent(e: MotionEvent) = d.dispatchTrackballEvent(e)
        override fun dispatchGenericMotionEvent(e: MotionEvent) = d.dispatchGenericMotionEvent(e)
        override fun dispatchPopulateAccessibilityEvent(e: AccessibilityEvent) = d.dispatchPopulateAccessibilityEvent(e)
        override fun onCreatePanelView(f: Int) = d.onCreatePanelView(f)
        override fun onCreatePanelMenu(f: Int, m: Menu) = d.onCreatePanelMenu(f, m)
        override fun onPreparePanel(f: Int, v: View?, m: Menu) = d.onPreparePanel(f, v, m)
        override fun onMenuOpened(f: Int, m: Menu) = d.onMenuOpened(f, m)
        override fun onMenuItemSelected(f: Int, i: MenuItem) = d.onMenuItemSelected(f, i)
        override fun onWindowAttributesChanged(a: WindowManager.LayoutParams) = d.onWindowAttributesChanged(a)
        override fun onContentChanged() = d.onContentChanged()
        override fun onWindowFocusChanged(h: Boolean) = d.onWindowFocusChanged(h)
        override fun onAttachedToWindow() = d.onAttachedToWindow()
        override fun onDetachedFromWindow() = d.onDetachedFromWindow()
        override fun onPanelClosed(f: Int, m: Menu) = d.onPanelClosed(f, m)
        override fun onSearchRequested() = d.onSearchRequested()
        override fun onSearchRequested(e: SearchEvent) = d.onSearchRequested(e)
        override fun onWindowStartingActionMode(c: ActionMode.Callback) = d.onWindowStartingActionMode(c)
        override fun onWindowStartingActionMode(c: ActionMode.Callback, t: Int) = d.onWindowStartingActionMode(c, t)
        override fun onActionModeStarted(m: ActionMode) = d.onActionModeStarted(m)
        override fun onActionModeFinished(m: ActionMode) = d.onActionModeFinished(m)
    }

    /** 점 (x,y)에 있는 가장 깊은 보이는 뷰. 눌리는 뷰(clickable)가 있으면 그걸 우선. */
    private fun hit(root: View, x: Int, y: Int): View? {
        val loc = IntArray(2)
        fun walk(v: View): View? {
            if (v.visibility != View.VISIBLE || v.alpha <= 0.01f) return null
            v.getLocationOnScreen(loc)
            if (x < loc[0] || y < loc[1] || x >= loc[0] + v.width || y >= loc[1] + v.height) return null
            if (v is ViewGroup) {
                for (i in v.childCount - 1 downTo 0) {
                    val r = walk(v.getChildAt(i))
                    if (r != null) return r
                }
            }
            return v
        }
        val leaf = walk(root) ?: return null
        var p: View? = leaf
        while (p != null) {
            if (p.isClickable || p.isLongClickable) return p
            p = p.parent as? View
        }
        return leaf
    }

    private fun describe(v: View?): String {
        if (v == null) return "없음"
        val kind = when (v) {
            is EditText -> return "입력창"
            is CompoundButton -> "스위치"
            is TextView -> "글자"
            is android.webkit.WebView -> return "웹화면"
            is android.view.SurfaceView -> return "지도"
            else -> if (v.isClickable) "버튼" else v.javaClass.simpleName
        }
        var label = (v as? TextView)?.text?.toString()?.trim()?.take(20)
        if (label.isNullOrEmpty()) label = v.contentDescription?.toString()?.take(20)
        if (label.isNullOrEmpty() && v is ViewGroup) label = firstText(v)
        val id = try { if (v.id != View.NO_ID) v.resources.getResourceEntryName(v.id) else "" } catch (_: Throwable) { "" }
        return "$kind'${label ?: ""}'" + if (id.isNotEmpty()) "($id)" else ""
    }

    private fun firstText(g: ViewGroup): String? {
        for (i in 0 until g.childCount) {
            val c = g.getChildAt(i)
            if (c is EditText) continue
            if (c is TextView && c.text.isNotBlank()) return c.text.toString().trim().take(20)
            if (c is ViewGroup) firstText(c)?.let { return it }
        }
        return null
    }
}
