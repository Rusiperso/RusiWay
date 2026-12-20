package com.tmap.nda

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * 2026-12-14 재억 지시: 카카오 길안내 중 "카메라·방지턱 같은 안전정보 멘트는 티맵 정보로, 회전·로터리는 카카오가" 말하게 함.
 * 카카오 SDK의 안전정보(Safety/SchoolZone) 멘트는 막고(KakaoGuidanceDelegate), 같은 내용을 티맵 안전정보(SdiDataRepository)로
 * 여기서 직접 말한다. 네이버 화면의 announceCamera와 같은 방식. 끄려면 [ENABLED]를 false(그러면 카카오 멘트도 안 막음). #문제시 원복
 */
object TmapSafetyVoice {
    const val ENABLED = true
    /** 12/20 재억 지적: 우리 TTS(구글 목소리)로 말하면 이상한 목소리. 끄고 티맵 SDK 본래 목소리를 쓴다(TmapAlarmFilter 강제모드). 다시 켜려면 true. #문제시 원복 */
    const val OWN_TTS = false

    private var tts: TextToSpeech? = null
    private var ready = false
    private val pending = ArrayList<String>()
    private var appliedVoice = ""
    private var announced = 0
    private var lastDist = Int.MAX_VALUE
    private var lastType = -1
    private var lastSpeakAt = 0L

    fun start(ctx: Context) {
        if (!ENABLED || !OWN_TTS || tts != null) return
        val app = ctx.applicationContext
        tts = TextToSpeech(app) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.KOREAN
                tts?.let { GuideVoice.applySaved(app, it) }
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                ready = true
                pending.forEach { say(app, it) }
                pending.clear()
            }
        }
    }

    fun stop() {
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
        tts = null; ready = false; pending.clear()
        announced = 0; lastDist = Int.MAX_VALUE; lastType = -1
    }

    private fun say(ctx: Context, text: String) {
        val prefs = ctx.getSharedPreferences("TmapNdaPrefs", Context.MODE_PRIVATE)
        if (prefs.getBoolean("kakao_muted", false)) return
        val want = GuideVoice.saved(ctx)
        if (want != appliedVoice) { tts?.let { GuideVoice.applySaved(ctx, it) }; appliedVoice = want }
        val vol = (VolumeHelper.guideVolumePercent(ctx) / 100f).coerceIn(0f, 1f)
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, vol) }
        lastSpeakAt = android.os.SystemClock.elapsedRealtime()
        tts?.speak(text.replace("주정차", "주차 정차"), TextToSpeech.QUEUE_ADD, params, "tmapsafety")
    }

    private fun speak(ctx: Context, text: String) {
        if (!ready) { pending.add(text); return }
        say(ctx, text)
    }

    /** 위치가 들어올 때마다 부름. 티맵이 알려주는 가장 가까운 안전정보를 단계별로 한 번씩 말한다. */
    fun tick(ctx: Context) {
        if (!ENABLED || !OWN_TTS) return
        try {
            val type = SdiDataRepository.sdiType
            val dist = SdiDataRepository.sdiDistance
            val limit = SdiDataRepository.sdiSpeedLimit
            val name = safetyName(type)
            if (name == null || dist <= 0) { announced = 0; lastDist = Int.MAX_VALUE; lastType = -1; return }
            // 거리가 다시 멀어졌거나 종류가 바뀌면 다른 카메라로 본다
            if (type != lastType || dist > lastDist + 150) announced = 0
            lastType = type; lastDist = dist
            val limitSay = if (limit >= 30) ". 제한속도는 ${limit}킬로미터입니다" else ""
            fun be(n: String) = if (n.endsWith("구간") || n.endsWith("지점")) "${n}입니다" else "$n${josa(n, "이", "가")} 있습니다"
            val t2 = SdiDataRepository.sdi2Type
            val d2 = SdiDataRepository.sdi2Distance
            val name2 = if (t2 != type && d2 > dist && d2 - dist <= 300) safetyName(t2) else null
            val tail = if (name2 != null) ". 이어서 ${be(name2)}" else ""
            fun full(front: String) = "$front ${be(name)}$tail$limitSay"
            val minimal = ctx.getSharedPreferences("TmapNdaPrefs", Context.MODE_PRIVATE).getBoolean("kakao_minimal_guide_enabled", false)
            if (minimal) {
                // 최소 안내(재억 지시 2026-12-14): 티맵 도로 제한속도 100 미만 = 500m·300m·잠시 후(100m) 3번, 100 이상 = 2km·1km·500m·잠시 후(100m) 4번
                val fast = SdiDataRepository.roadLimitSpeed >= 100
                val stages = if (fast) intArrayOf(2000, 1000, 500, 100) else intArrayOf(500, 300, 100)
                val idx = stages.indexOfLast { dist <= it }
                if (idx < 0 || announced > idx) return
                announced = idx + 1
                val st = stages[idx]
                val text = when {
                    idx == stages.size - 1 -> full("잠시 후")
                    st >= 1000 -> full("${st / 1000}킬로미터 앞,")
                    else -> full("${st}미터 앞,")
                }
                speak(ctx, text)
                return
            }
            when {
                announced == 0 && dist <= 600 -> {
                    val d = (dist / 100 * 100).coerceAtLeast(100)
                    speak(ctx, full("${d}미터 앞,"))
                    announced = if (dist <= 200) 2 else 1
                }
                announced == 1 && dist <= 200 -> {
                    speak(ctx, full("잠시 후"))
                    announced = 2
                }
            }
        } catch (e: Exception) {
            NavLogger.e(ctx, "[티맵안전멘트] 예외: ${e.message}")
        }
    }

    private fun safetyName(type: Int): String? = when (type) {
        0 -> "신호 과속 단속 카메라"; 1 -> "과속 단속 카메라"; 2 -> "구간 단속 시작 지점"; 3 -> "구간 단속 종료 지점"; 4 -> "구간 단속 구간"
        6 -> "신호위반 단속 카메라"; 7 -> "이동식 단속 카메라"; 8 -> "과속 위험 구간"; 9 -> "버스전용차로 단속 구간"; 11 -> "갓길 단속 구간"
        12 -> "끼어들기 단속 구간"; 13 -> "교통정보 수집 구간"; 15 -> "과적 차량 단속 구간"; 16 -> "적재 불량 단속 구간"; 17 -> "주차 정차 위반 단속 구간"
        19 -> "철도 건널목"; 20 -> "어린이 보호구역"; 22 -> "과속방지턱"; 25 -> "휴게소"; 26 -> "톨게이트"; 27 -> "안개 주의 구간"; 29 -> "사고 다발 구간"
        30 -> "급커브 구간"; 32 -> "급경사 구간"; 33 -> "야생동물 사고 구간"
        else -> null
    }

    private fun josa(word: String, withFinal: String, without: String): String {
        val c = word.lastOrNull() ?: return without
        if (c !in '가'..'힣') return without
        return if ((c - '가') % 28 != 0) withFinal else without
    }
}
