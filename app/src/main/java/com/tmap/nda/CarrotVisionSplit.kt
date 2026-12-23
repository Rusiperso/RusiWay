package com.tmap.nda

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.MutableContextWrapper
import android.os.Handler
import android.os.Looper
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

/**
 * 시험(12/18): 콤마 ip:7000 당근 화면(비전)을 앱 안에 웹 화면으로 띄우고, 지도 화면과 나눠 보여준다.
 * 설정 → 공통 설정 → 화면 에서 켜고 끄며, 방향/순서/크기를 고른다. 꺼두면 예전과 똑같음. #문제시 원복
 */
object CarrotVisionSplit {
    const val PREF_ON = "carrot_vision_split"
    const val PREF_VERTICAL = "carrot_vision_split_vertical"
    const val PREF_VISION_FIRST = "carrot_vision_first"
    const val PREF_RATIO = "carrot_vision_ratio"
    const val PREF_AUTOSTART = "carrot_vision_autostart"

    private class VisionWebView(val ctxw: MutableContextWrapper) : WebView(ctxw) {
        var key: String = ""
        var loadedUrl: String = ""
    }

    // 12/22: 티맵↔카카오↔네이버 화면을 오가도 비전이 다시 시작되지 않게, 웹 화면 하나를 앱 전체에서 같이 쓰고
    // 화면이 바뀔 때는 파괴하지 않고 새 화면으로 옮겨 붙인다. 화면에 안 붙은 채 30초가 지나면 정리. #문제시 원복
    private var shared: VisionWebView? = null
    private val handler = Handler(Looper.getMainLooper())
    private var destroyTask: Runnable? = null
    private const val DETACH_KEEP_MS = 30_000L

    private fun destroyShared() {
        destroyTask?.let { handler.removeCallbacks(it) }
        destroyTask = null
        val web = shared ?: return
        shared = null
        (web.parent as? ViewGroup)?.removeView(web)
        web.stopLoading()
        web.destroy()
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun sync(activity: Activity) {
        val content = activity.findViewById<ViewGroup>(android.R.id.content) as? FrameLayout ?: return
        val root = content.getChildAt(0) ?: return
        if (root is VisionWebView) return
        val prefs = activity.getSharedPreferences("TmapNdaPrefs", Context.MODE_PRIVATE)
        val on = prefs.getBoolean(PREF_ON, false)
        val ip = OpenpilotStateRepository.state.value?.ip?.takeIf { it.isNotBlank() && it != "-" }
        val existing = shared

        if (!on || ip == null) {
            if (existing != null) {
                destroyShared()
                val lp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                root.layoutParams = lp
            }
            return
        }

        val w = content.width
        val h = content.height
        if (w <= 0 || h <= 0) {
            content.post { sync(activity) }
            return
        }
        val vertical = prefs.getBoolean(PREF_VERTICAL, false)
        val visionFirst = prefs.getBoolean(PREF_VISION_FIRST, true)
        val ratio = prefs.getInt(PREF_RATIO, 50).coerceIn(30, 80)
        val key = "$ip|$vertical|$visionFirst|$ratio|$w|$h"
        if (existing != null && existing.key == key && existing.parent === content) return

        val host = if (ip.contains(':')) "[$ip]" else ip
        val url = "http://$host:7000"
        destroyTask?.let { handler.removeCallbacks(it) }
        destroyTask = null
        if (existing != null) {
            // 다른 화면에 붙어 있던(또는 떼어 둔) 웹 화면을 이 화면으로 옮김 - 다시 불러오지 않음
            if (existing.parent !== content) {
                (existing.parent as? ViewGroup)?.removeView(existing)
                existing.ctxw.baseContext = activity
                content.addView(existing)
            }
            if (existing.loadedUrl != url) { existing.loadedUrl = url; existing.loadUrl(url) }
        }
        val web = existing ?: VisionWebView(MutableContextWrapper(activity)).apply {
            this.loadedUrl = url
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            webViewClient = object : WebViewClient() {
                override fun onReceivedError(view: WebView?, request: android.webkit.WebResourceRequest?, error: android.webkit.WebResourceError?) {
                    // 콤마가 아직 안 떠서 못 불러왔으면 3초 뒤 다시 시도 (자동 시작이 켜져 있을 때만)
                    if (request?.isForMainFrame == true && prefs.getBoolean(PREF_AUTOSTART, false)) view?.postDelayed({ view.reload() }, 3000)
                }
                override fun onPageFinished(view: WebView?, u: String?) {
                    // 12/19: 자동 시작 - 화면에 "주행 비전 시작" 버튼이 나타나면 눌러줌(최대 20초). #문제시 원복
                    if (!prefs.getBoolean(PREF_AUTOSTART, false)) return
                    // 12/20: 예전엔 글자가 들어 있는 첫 요소(버튼을 감싼 바깥 칸)를 눌러서 버튼이 안 눌렸음. 버튼(btnStartVision)을 직접 누름.
                    view?.evaluateJavascript(
                        "(function(){var n=0;var t=setInterval(function(){n++;var b=document.getElementById('btnStartVision');" +
                        "if(!b){var bs=document.querySelectorAll('button');for(var i=0;i<bs.length;i++){if((bs[i].textContent||'').indexOf('주행 비전 시작')>=0){b=bs[i];break;}}}" +
                        "if(b&&b.offsetParent!==null){b.click();clearInterval(t);return;}" +
                        "if(n>120)clearInterval(t);},500);})();", null)
                }
            }
            loadUrl(url)
            content.addView(this)
            shared = this
        }
        web.key = key

        val visPx = if (vertical) h * ratio / 100 else w * ratio / 100
        val wayGravity: Int
        val visGravity: Int
        if (vertical) {
            wayGravity = if (visionFirst) Gravity.BOTTOM else Gravity.TOP
            visGravity = if (visionFirst) Gravity.TOP else Gravity.BOTTOM
            web.layoutParams = FrameLayout.LayoutParams(w, visPx, visGravity)
            root.layoutParams = FrameLayout.LayoutParams(w, h - visPx, wayGravity)
        } else {
            wayGravity = if (visionFirst) Gravity.END else Gravity.START
            visGravity = if (visionFirst) Gravity.START else Gravity.END
            web.layoutParams = FrameLayout.LayoutParams(visPx, h, visGravity)
            root.layoutParams = FrameLayout.LayoutParams(w - visPx, h, wayGravity)
        }
        web.requestLayout()
    }

    /** 화면이 닫힐 때 웹 화면 정리 */
    fun release(activity: Activity) {
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val web = shared ?: return
        if (web.parent !== content) return   // 이미 다른 화면으로 옮겨 갔으면 건드리지 않음
        content.removeView(web)
        web.ctxw.baseContext = activity.applicationContext
        destroyTask?.let { handler.removeCallbacks(it) }
        val task = Runnable { if (shared === web && web.parent == null) destroyShared() }
        destroyTask = task
        handler.postDelayed(task, DETACH_KEEP_MS)
    }
}
