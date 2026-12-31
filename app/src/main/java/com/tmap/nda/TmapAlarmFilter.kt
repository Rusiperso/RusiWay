package com.tmap.nda

/**
 * 2026-11-12 재억 요청 - 티맵 SDK가 안내 문장 앞에 붙이는 알림음("띵"/"띵띵"/"띠리링") 중
 * 카메라·과속 관련만 "제한속도의 110%를 넘을 때만" 나오게 함(카카오·네이버 화면과 같은 기준).
 * 안내 문장(방지턱 등)은 그대로 둠. 빌드 플러그인(AudioFocusInterceptorPlugin)이 티맵 UI SDK의
 * audio.n.a(List, …) (SDK 0166 기준) 맨 앞에서 [filter]를 호출하게 끼워 넣음. 스위치 [PREF_KEY]를 끄면 원래대로. #문제시 원복
 *
 * 알림음 번호(SDK 내부 표, 코드로 확인): 25=클릭 26=시계 27=경로이탈 28=안내종료 29=고정카메라300m 30=고정카메라600m
 * 33=이동식카메라300m 34=과속 39=카메라통과 41=일반 안내 알림("띵", 턴 안내 앞에도 붙음)
 * 41은 같은 목록에 단속·사고다발 같은 안전정보 문장이 있을 때만 걸러냄(턴 안내 소리는 살림).
 */
object TmapAlarmFilter {
    const val PREF_KEY = "tmap_camera_chime_gate"
    private val GATED = setOf("29", "30", "33", "34", "39")
    private val TAG_REGEX = Regex("<[^>]*>")
    private val SAFETY_WORDS = listOf("카메라", "단속", "사고", "과속", "구간", "안전운전", "스쿨존", "보호구역")

    /** 알림음만 있던 목록이 통째로 비면 이 객체를 돌려줌(플러그인이 재생 자체를 건너뜀). */
    @JvmField
    val DROP: List<String> = ArrayList()

    private val heldSince = java.util.WeakHashMap<List<String>, Long>()

    /** 빌드 플러그인이 티맵 음성 함수 맨 앞에서 부름. 거른 뒤, 카카오가 말하는 중이면 붙잡았다가 같은 함수를 다시 부름(VoiceGate). #문제시 원복: filter(list)만 반환 */
    @JvmStatic
    fun gate(player: Any, list: List<String>, flag: Boolean, callback: Any?): List<String> {
        val out = filter(list)
        if (out === DROP || !VoiceGate.ENABLED) return out
        try {
            if (out.none { !it.contains("<alarm>") }) return out       // 알림음만 있는 것은 붙잡지 않음
            val wait = VoiceGate.kakaoWaitMs()
            if (wait <= 0L) { heldSince.remove(list); VoiceGate.tmapSpeaks(out); return out }
            val now = android.os.SystemClock.elapsedRealtime()
            val since = heldSince.getOrPut(list) { now }
            if (now - since + wait > VoiceGate.MAX_WAIT_MS) {
                heldSince.remove(list)
                NavLogger.d("[음성순서] 너무 늦어져서 티맵 멘트 버림")
                return DROP
            }
            val again = player.javaClass.methods.first { it.name == "a" && it.parameterTypes.size == 3 }
            NavLogger.d("[음성순서] 카카오가 말하는 중 - 티맵 멘트를 ${wait}ms 뒤에 냄")
            VoiceGate.later(wait) {
                try { again.invoke(player, list, flag, callback) } catch (e: Exception) { NavLogger.e("[음성순서] 티맵 다시 부르기 실패: ${e.message}") }
            }
            return DROP
        } catch (e: Exception) {
            NavLogger.e("[음성순서] 예외: ${e.message}")
            return out
        }
    }

    @JvmStatic
    fun filter(list: List<String>): List<String> {
        try {
            if (list.isEmpty() || !enabled()) return list
            if (VolumeHelper.tmapForcedMute) return forcedFilter(list)
            var out: ArrayList<String>? = null
            val safetyText = list.any { !it.contains("<alarm>") && TAG_REGEX.replace(it, "").let { t -> SAFETY_WORDS.any { w -> t.contains(w) } } }
            // 2026-12-10 진단: 티맵이 읽으려는 안내 문장 목록을 남김("00m 앞 과속단속 구간" 멘트가 요청되는지 확인용).
            NavLogger.d("[티맵음성요청] 목록=${list.map { TAG_REGEX.replace(it, "").trim().take(60) }} 안내음량저장=${NavLogger.appContext?.getSharedPreferences("TmapNdaPrefs", android.content.Context.MODE_PRIVATE)?.getInt("guide_volume_percent", -1)}")
            for ((i, item) in list.withIndex()) {
                if (!item.contains("<alarm>")) { out?.add(item); continue }
                val code = TAG_REGEX.replace(item, "").trim()
                // 2026-11-15 진단 - 필터가 걸리지 않던 원인 확인용. 알림음이 들어올 때마다 번호와 전체 목록을 남김.
                if (code !in GATED && !(code == "41" && safetyText)) NavLogger.d("[티맵알림음] 걸러내지 않는 번호=$code 목록=$list")
                if ((code in GATED || (code == "41" && safetyText)) && !isOver110(code)) {
                    if (out == null) { out = ArrayList(list.subList(0, i)) }
                    continue
                }
                out?.add(item)
            }
            return when {
                out == null -> list
                out.isEmpty() -> DROP
                else -> out
            }
        } catch (e: Exception) {
            NavLogger.e("[티맵알림음] 필터 예외: ${e.message}")
            return list
        }
    }

    // 12/20 카카오·네이버 길안내 중: 티맵 SDK 본래 목소리로 카메라·방지턱 같은 안전정보 멘트만 낸다(재억 지시).
    // 회전 안내·"경로 안내 시작" 같은 나머지 문장과 단독 알림음(과속 34 등, 카카오·네이버가 따로 냄)은 전부 버린다.
    // 문장 앞에 붙는 카메라 알림음(29/30/33)은 기존처럼 110%+1 넘을 때만. #문제시 원복: 이 분기 제거
    private val FORCED_WORDS = listOf("카메라", "단속", "사고", "과속", "구간", "안전운전", "스쿨존", "보호구역", "방지턱", "급커브", "교통약자", "낙석", "결빙", "안개", "졸음")
    private fun forcedFilter(list: List<String>): List<String> {
        val out = ArrayList<String>()
        // 12/23 재억 제보("단속구간입니다"만 말함): 티맵은 한 문장을 "600미터앞에" / "시속 60km" / "…단속 구간입니다" 토막으로 주므로
        // 토막별로 거르면 거리·제한속도가 잘린다. 안전정보 토막이 하나라도 있으면 문장 토막은 전부 살린다. #문제시 원복: 토막마다 FORCED_WORDS 검사
        val hasSentence = list.any { item -> !item.contains("<alarm>") && TAG_REGEX.replace(item, "").let { t -> FORCED_WORDS.any { t.contains(it) } } }
        for (item in list) {
            if (item.contains("<alarm>")) {
                val code = TAG_REGEX.replace(item, "").trim()
                if (code in setOf("29", "30", "33") && isOver110(code)) out.add(item)
                continue
            }
            if (hasSentence) out.add(item)
        }
        NavLogger.d("[티맵음성강제모드] 목록=${list.map { TAG_REGEX.replace(it, "").trim().take(40) }} → ${if (hasSentence) "통과 ${out.size}개" else "버림"}")
        return if (!hasSentence) DROP else out
    }

    private fun enabled(): Boolean {
        val ctx = NavLogger.appContext ?: return true
        return ctx.getSharedPreferences("TmapNdaPrefs", android.content.Context.MODE_PRIVATE)
            .getBoolean(PREF_KEY, true)
    }

    /** 속도가 제한의 110%를 넘으면 true(소리 허용). 속도/제한을 모르면 true(안전 쪽으로 소리는 살림). */
    private fun isOver110(code: String): Boolean {
        val now = System.currentTimeMillis()
        val speed = SdiDataRepository.lastSpeedKph
        val fresh = now - SdiDataRepository.lastSpeedAtMs <= 5000L
        val camera = SdiDataRepository.sdiSpeedLimit
        val limit = if (SdiDataRepository.isNearCameraEvent() && camera >= 30) camera else SdiDataRepository.roadLimitSpeed
        val allow = when {
            !fresh || limit < 30 -> true
            else -> speed > limit * 1.1 + OverSpeedRule.GPS_MARGIN_KPH
        }
        NavLogger.d("[티맵알림음] 번호=$code 속도=$speed 제한=$limit(×1.1=${limit * 1.1}) 결과=${if (allow) "소리 허용" else "소리 제거"}")
        return allow
    }
}
