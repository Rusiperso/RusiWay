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
        const val PREF_ALIASES_FOR = "wake_word_aliases_for"
        const val PREF_ALIASES = "wake_word_aliases"   // 이름 등록 때 폰이 실제로 적어준 글자들(줄바꿈으로 구분)
        @Volatile var paused = false                    // 이름 등록 중에는 평소 듣기를 멈춤

        private fun normS(s: String) = s.replace(" ", "").replace(",", "").replace(".", "").lowercase()

        /** 한글을 자모로 풀되 비슷한 소리(ㅐ/ㅔ, 받침 ㅇ 등)는 같게 만들어 소리 비교용으로 씀 */
        fun sound(s: String): String {
            val cho = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
            val jung = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
            val jong = " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"
            val sb = StringBuilder()
            for (ch in s) {
                if (ch in '가'..'힣') {
                    val c = ch - '가'
                    val j = jung[(c % 588) / 28]
                    sb.append(cho[c / 588].let { if (it == 'ㅇ') "" else it.toString() })
                    sb.append(when (j) { 'ㅐ' -> 'ㅔ'; 'ㅒ' -> 'ㅖ'; 'ㅙ', 'ㅞ', 'ㅚ' -> 'ㅔ'; else -> j })
                    val t = jong[c % 28]
                    if (t != ' ') sb.append(t)
                } else sb.append(ch)
            }
            return sb.toString()
        }

        fun editDistance(a: String, b: String): Int {
            val d = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                var prev = d[0]; d[0] = i
                for (j in 1..b.length) {
                    val tmp = d[j]
                    d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                    prev = tmp
                }
            }
            return d[b.length]
        }

        /**
         * 이름 등록: 이름을 3번 말하게 하고, 폰이 그 소리를 어떤 글자로 적는지 전부 저장.
         * 나중에 그 글자들 중 하나가 들리면 호출로 침.
         */
        fun register(activity: Activity, name: String, say: (String) -> Unit, done: (Int) -> Unit) {
            val prefs = activity.getSharedPreferences("TmapNdaPrefs", Context.MODE_PRIVATE)
            if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                activity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
                say("마이크 권한을 허용한 뒤 다시 눌러주세요"); return
            }
            if (!SpeechRecognizer.isRecognitionAvailable(activity)) { say("이 기기는 음성인식을 쓸 수 없어요"); return }
            paused = true
            val heard = LinkedHashSet<String>()
            val h = Handler(Looper.getMainLooper())
            var okRounds = 0
            var tries = 0
            fun finish() {
                paused = false
                val keep = heard.filter { it.length in 2..20 }
                prefs.edit().putString(PREF_NAME, name).putString(PREF_ALIASES_FOR, name).putString(PREF_ALIASES, keep.joinToString("\n")).apply()
                android.util.Log.i("WakeWord", "이름 등록 '$name' → $keep")
                say(if (keep.isEmpty()) "잘 못 들었어요. 다시 해주세요" else "등록했어요 (${keep.size}가지 소리)")
                done(keep.size)
            }
            fun round() {
                if (okRounds >= 3 || tries >= 6) { finish(); return }
                tries++
                say("\"$name\" 라고 말해주세요 (${okRounds + 1}/3)")
                val r = SpeechRecognizer.createSpeechRecognizer(activity)
                r.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(p: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(v: Float) {}
                    override fun onBufferReceived(b: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onEvent(t: Int, p: Bundle?) {}
                    override fun onPartialResults(p: Bundle?) {}
                    override fun onResults(res: Bundle?) {
                        val l = res?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                        l.map { normS(it) }.filter { it.isNotEmpty() }.forEach { heard.add(it) }
                        if (l.isNotEmpty()) okRounds++
                        try { r.destroy() } catch (_: Exception) {}
                        h.postDelayed({ round() }, 900)
                    }
                    override fun onError(e: Int) {
                        try { r.destroy() } catch (_: Exception) {}
                        h.postDelayed({ round() }, 600)
                    }
                })
                r.startListening(android.content.Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                })
            }
            h.postDelayed({ round() }, 700)
        }
    }

    private fun wl(m: String) { android.util.Log.i("WakeWord", m); NavLogger.d(activity, m) }
    // 듣기를 시작할 때마다 나는 "띠링" 소리(알림 소리 쪽)를 듣는 동안만 막음. 호출이 되거나 화면을 떠나면 원래대로 돌려놓음.
    private var weMuted = false
    private val am get() = activity.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
    private fun muteBeep() {
        if (weMuted) return
        try {
            if (am.isStreamMute(android.media.AudioManager.STREAM_NOTIFICATION)) return // 이미 꺼져 있으면 건드리지 않음
            am.adjustStreamVolume(android.media.AudioManager.STREAM_NOTIFICATION, android.media.AudioManager.ADJUST_MUTE, 0)
            weMuted = true
            prefs.edit().putBoolean("wake_beep_muted", true).apply()
        } catch (e: Exception) { wl("[호출어] 띠링 소리 막기 실패: ${e.message}") }
    }
    private fun unmuteBeep() {
        if (!weMuted) return
        weMuted = false
        try { am.adjustStreamVolume(android.media.AudioManager.STREAM_NOTIFICATION, android.media.AudioManager.ADJUST_UNMUTE, 0) } catch (_: Exception) {}
        prefs.edit().putBoolean("wake_beep_muted", false).apply()
    }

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
        // 앱이 꺼지는 바람에 소리 막은 채로 남았으면 복구
        if (prefs.getBoolean("wake_beep_muted", false) && !weMuted) {
            try { am.adjustStreamVolume(android.media.AudioManager.STREAM_NOTIFICATION, android.media.AudioManager.ADJUST_UNMUTE, 0) } catch (_: Exception) {}
            prefs.edit().putBoolean("wake_beep_muted", false).apply()
        }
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
        // 듣기를 끊을 때도 "띠링"이 한 번 나서, 바로 풀지 않고 잠시 뒤에 풀어줌(그 사이 다시 듣기 시작했으면 풀지 않음)
        handler.postDelayed({ if (!wanted || !running) unmuteBeep() }, 2000)
    }

    private fun ensure() {
        val enabled = prefs.getBoolean(PREF_ENABLED, false)
        if (paused) { if (running) release(); unmuteBeep(); return }
        if (!enabled) { if (running) release(); unmuteBeep(); return }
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
            muteBeep()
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

    /** 이름 앞 인사말("헤이" 등)은 자주 다르게 들려서, 앞 인사말은 빼고 이름 부분만 비교함 */
    private fun core(): String {
        val full = norm(name())
        for (g in listOf("헤이", "헤일", "해이", "에이", "헤어", "hey", "hay")) {
            if (full.startsWith(g) && full.length - g.length >= 2) return full.substring(g.length)
        }
        return full
    }

    /** 말 속에서 호출어를 찾아 그 뒤에 남은 말을 돌려줌. 못 찾으면 null */
    private fun find(n: String): String? {
        // 1) 이름 그대로 / 등록 때 폰이 적어준 글자 그대로
        val aliases = (if (prefs.getString(PREF_ALIASES_FOR, "") == name()) prefs.getString(PREF_ALIASES, "").orEmpty() else "").split("\n").filter { it.length >= 2 }
        val exact = (listOf(core()) + aliases).filter { it.isNotEmpty() }.sortedByDescending { it.length }
        for (w in exact) { val i = n.indexOf(w); if (i >= 0) return n.substring(i + w.length) }
        // 2) 소리가 거의 같은 글자(자모 비교, 한 글자 차이까지)
        val targets = (listOf(core()) + aliases).map { sound(it) }.filter { it.length >= 5 }.distinct()
        for (t in targets) {
            for (len in (t.length - 1)..(t.length + 1)) {
                if (len <= 0) continue
                val nn = n
                for (start in 0..(nn.length - 1)) {
                    // n의 start부터 글자 몇 개가 소리로 len 자모쯤 되는지 찾음
                    var j = start; var snd = ""
                    while (j < nn.length && snd.length < len) { snd += sound(nn[j].toString()); j++ }
                    if (snd.length == len && editDistance(snd, t) <= 1 && j - start >= 2) return nn.substring(j)
                }
            }
        }
        return null
    }

    /** 들린 말(여러 후보)에서 호출어를 찾아 반응. 반응했으면 true */
    fun feed(candidates: List<String>, source: String): Boolean {
        for (c in candidates) {
            val rest = find(norm(c)) ?: continue
            wl("[호출어] 반응($source): '$c' → 명령='$rest'")
            release()
            unmuteBeep()
            onWake(rest)
            return true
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
