package com.tmap.nda

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * 호출어("헤이 루시" 등) 듣기. 화면(MapActivity)이 떠 있는 동안만 마이크를 열어 계속 듣다가,
 * 호출어가 들리면 뒤에 붙은 명령은 바로 실행하고, 호출어만 들렸으면 평소 음성검색을 띄움.
 * 호출어는 설정(wake_word_name)에서 사용자가 바꿈. 기본 꺼짐.
 */
class WakeWordListener(
    private val activity: Activity,
    private val onWake: (command: String) -> Unit
) {
    companion object {
        const val PREF_ENABLED = "wake_word_enabled"
        const val PREF_NAME = "wake_word_name"
        const val DEFAULT_NAME = "헤이 루시"
        const val ACTION_TEST = "com.tmap.nda.WAKE_TEST"
        const val REQ_MIC = 7731
    }

    private fun wl(m: String) { android.util.Log.i("WakeWord", m); NavLogger.d(activity, m) }
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var running = false
    private var wanted = false
    private var asked = false
    private var asked2 = false

    private val prefs get() = activity.getSharedPreferences("TmapNdaPrefs", Context.MODE_PRIVATE)
    private fun name() = prefs.getString(PREF_NAME, DEFAULT_NAME)?.trim().orEmpty().ifEmpty { DEFAULT_NAME }
    private fun norm(s: String) = s.replace(" ", "").replace(",", "").replace(".", "").lowercase()

    private val tick = object : Runnable {
        override fun run() {
            if (!wanted) return
            ensure()
            handler.postDelayed(this, 3000)
        }
    }

    /** 화면이 앞에 올 때 호출 */
    fun start() {
        wl("[호출어] start 호출 enabled=${prefs.getBoolean(PREF_ENABLED, false)}")
        wanted = true
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    /** 화면이 뒤로 가거나 음성검색을 띄울 때 호출 */
    fun stop() {
        wanted = false
        handler.removeCallbacks(tick)
        release()
    }

    private fun ensure() {
        val enabled = prefs.getBoolean(PREF_ENABLED, false)
        if (!enabled) { if (running) release(); return }
        if (running) return
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            if (!asked) {
                asked = true
                activity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
            }
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(activity)) { if (!asked2) { asked2 = true; wl("[호출어] 이 기기는 음성인식 서비스를 못 씀") }; return }
        try {
            val r = SpeechRecognizer.createSpeechRecognizer(activity)
            r.setRecognitionListener(listener)
            recognizer = r
            running = true
            r.startListening(Intent())
            wl("[호출어] 듣기 시작 (호출어='${name()}')")
        } catch (e: Exception) {
            wl("[호출어] 시작 실패: ${e.message}")
            release()
        }
    }

    private fun Intent() = android.content.Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
    }

    private fun release() {
        running = false
        try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
    }

    /** 들린 말(여러 후보)에서 호출어를 찾아 반응. 반응했으면 true */
    fun feed(candidates: List<String>, source: String): Boolean {
        val wake = norm(name())
        for (c in candidates) {
            val n = norm(c)
            val i = n.indexOf(wake)
            if (i >= 0) {
                val rest = n.substring(i + wake.length)
                wl("[호출어] 반응($source): '$c' → 명령='$rest'")
                release()
                onWake(rest)
                return true
            }
        }
        return false
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
        override fun onPartialResults(partialResults: Bundle?) {
            val l = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return
            if (l.isNotEmpty()) wl("[호출어] 들림(부분): ${l.first()}")
        }
        override fun onResults(results: Bundle?) {
            val l = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            if (l.isNotEmpty()) wl("[호출어] 들림: ${l.first()}")
            if (feed(l, "마이크")) return
            running = false
            try { recognizer?.destroy() } catch (_: Exception) {}
            recognizer = null
            if (wanted) handler.postDelayed({ ensure() }, 100)
        }
        override fun onError(error: Int) {
            android.util.Log.i("WakeWord", "오류코드 $error")
            running = false
            try { recognizer?.destroy() } catch (_: Exception) {}
            recognizer = null
            if (wanted) handler.postDelayed({ ensure() }, if (error == 7 || error == 6) 100L else 1500L)
        }
    }
}
