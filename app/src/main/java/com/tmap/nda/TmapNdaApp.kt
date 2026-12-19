package com.tmap.nda

import android.app.Application
import android.content.Context
import android.os.Process
import android.os.SystemClock

/**
 * 12/17 시작 지연 원인 확인용(엘살 카링킷에서 앱이 켜지기 전 5초). 프로세스가 시작된 뒤
 * "앱 코드가 처음 실행되는 시점"과 "Application 준비가 끝난 시점"을 로그로 남겨서,
 * 5초 중 얼마가 코드 읽기(그 전)이고 얼마가 시작 준비(그 후)인지 가른다. 이 파일과 매니페스트 android:name만 지우면 원복. #문제시 원복
 */
class TmapNdaApp : Application() {
    private var attachMs = -1L

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        attachMs = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
    }

    override fun onCreate() {
        super.onCreate()
        NavLogger.appContext = applicationContext
        ActionLog.install(this)
        try {
            val now = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
            NavLogger.d(this, "[시작시간] Application 첫 실행 = 프로세스 시작 후 ${attachMs}ms, Application.onCreate 도달 = ${now}ms")
        } catch (_: Throwable) { }
    }
}
