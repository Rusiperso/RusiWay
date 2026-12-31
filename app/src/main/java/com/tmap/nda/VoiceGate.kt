package com.tmap.nda

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * 12/27 재억 지적: 티맵 안전정보 멘트와 카카오 길안내 음성이 같이 나옴. 먼저 말하는 쪽이 끝날 때까지 다른 쪽을 기다리게 함.
 * - 카카오가 말하는 중 → 티맵 문장을 붙잡았다가 뒤에 다시 부름(TmapAlarmFilter.gate).
 * - 티맵이 말하는 중 → 카카오 SDK 재생을 막고, 받은 음성 조각을 잠시 뒤 우리가 직접 틀어줌.
 * 끄려면 [ENABLED]를 false. #문제시 원복
 */
object VoiceGate {
    const val ENABLED = true
    const val MAX_WAIT_MS = 8000L          // 이보다 오래 기다려야 하면 티맵 멘트는 버림(카메라를 이미 지났을 수 있음)
    private const val KAKAO_MAX_WAIT_MS = 6000L   // 이보다 길면 카카오 회전 안내는 겹치더라도 바로 냄
    private const val KAKAO_DEFAULT_MS = 4000L
    private const val GAP_MS = 200L

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var tmapUntil = 0L
    @Volatile private var kakaoUntil = 0L

    private fun now() = SystemClock.elapsedRealtime()
    fun tmapWaitMs(): Long = (tmapUntil - now()).coerceAtLeast(0L)
    fun kakaoWaitMs(): Long = (kakaoUntil - now()).coerceAtLeast(0L)

    /** 티맵은 끝나는 시점을 알려주지 않아서 글자 수로 어림함. */
    fun tmapSpeaks(list: List<String>) {
        val chars = list.filter { !it.contains("<alarm>") }.sumOf { s -> s.replace(Regex("<[^>]*>"), "").count { it != ' ' } }
        if (chars == 0) return
        tmapUntil = maxOf(tmapUntil, now()) + 500L + chars * 170L
    }

    fun kakaoSpeaks(durationMs: Long) {
        kakaoUntil = now() + (if (durationMs in 300L..20_000L) durationMs else KAKAO_DEFAULT_MS)
    }

    fun kakaoFinished() { kakaoUntil = 0L }

    fun later(delayMs: Long, block: () -> Unit) { main.postDelayed({ block() }, delayMs + GAP_MS) }

    /** 티맵이 말하는 중이면 카카오 음성을 맡아 두었다가 뒤에 틀고 true. 그럴 필요가 없거나 못 하면 false(SDK가 그대로 재생). */
    fun deferKakao(ctx: Context, clips: List<ByteArray>): Boolean {
        val wait = tmapWaitMs()
        if (!ENABLED || wait <= 0L || wait > KAKAO_MAX_WAIT_MS || clips.isEmpty()) return false
        val app = ctx.applicationContext
        val copy = clips.map { it.copyOf() }
        kakaoUntil = now() + wait + KAKAO_DEFAULT_MS
        NavLogger.d(app, "[음성순서] 티맵이 말하는 중 - 카카오 음성을 ${wait}ms 뒤에 냄")
        later(wait) { play(app, copy, 0) }
        return true
    }

    private fun play(ctx: Context, clips: List<ByteArray>, index: Int) {
        if (index >= clips.size) { kakaoFinished(); return }
        if (ctx.getSharedPreferences("TmapNdaPrefs", Context.MODE_PRIVATE).getBoolean("kakao_muted", false)) { kakaoFinished(); return }
        val data = clips[index]
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            player.setDataSource(object : MediaDataSource() {
                override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                    if (position >= data.size) return -1
                    val n = minOf(size, data.size - position.toInt())
                    System.arraycopy(data, position.toInt(), buffer, offset, n)
                    return n
                }
                override fun getSize() = data.size.toLong()
                override fun close() {}
            })
            val vol = (VolumeHelper.guideVolumePercent(ctx) / 100f).coerceIn(0f, 1f)
            player.setVolume(vol, vol)
            player.setOnCompletionListener { it.release(); play(ctx, clips, index + 1) }
            player.setOnErrorListener { mp, what, _ -> mp.release(); NavLogger.e(ctx, "[음성순서] 재생 오류 $what"); kakaoFinished(); true }
            player.prepare()
            kakaoUntil = now() + player.duration.coerceAtLeast(500)
            player.start()
        } catch (e: Exception) {
            player.release()
            kakaoFinished()
            NavLogger.e(ctx, "[음성순서] 늦춘 카카오 음성 재생 실패: ${e.message}")
        }
    }
}
