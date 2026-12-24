package com.tmap.nda

import android.app.Activity
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper

/**
 * 재억 제보(2026-12-24): "앱 종료"를 누르거나 최근 앱에서 밀어서 꺼도 사고 팝업이 뜸 -
 * 사고 감시 서비스가 안 꺼져서 안드로이드가 되살렸음. 종료할 때 끌 것을 여기 한 곳에 모음.
 * 설정 스위치 값은 그대로라 다음에 앱을 켜면 다시 감시한다. #문제시 원복
 */
object AppExit {
    fun stopServices(ctx: Context) {
        ctx.stopService(Intent(ctx, IncidentWatchService::class.java))
        ctx.stopService(Intent(ctx, UdpSenderService::class.java))
    }

    /**
     * "앱 종료" 버튼. 재억 제보(2026-12-25, 영상): 지도 화면만 닫히고 밑의 시작 화면이 되살아나
     * 자동 시작으로 앱이 다시 켜짐. 그래서 화면 묶음(태스크)을 통째로 지우고,
     * 화면이 다 닫힌 뒤에 프로세스를 끈다. #문제시 원복
     */
    fun exit(activity: Activity) {
        NavLogger.d(activity, "[앱종료] 버튼 - 서비스 끄고 화면 전부 지움")
        stopServices(activity)
        activity.getSystemService(ActivityManager::class.java)?.appTasks?.forEach {
            runCatching { it.finishAndRemoveTask() }
        }
        activity.finishAffinity()
        Handler(Looper.getMainLooper()).postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 700L)
    }

    /** 최근 앱에서 밀어서 끈 경우. 서비스의 onTaskRemoved에서 부른다. */
    fun onSwipedAway(ctx: Context, rootIntent: Intent?) {
        // 설정 변경 후 재시작용 중간 화면이 사라지는 것은 종료가 아님
        if (rootIntent?.component?.className == RestartTrampolineActivity::class.java.name) return
        NavLogger.d(ctx, "[앱종료] 최근 앱에서 밀어서 종료 - 서비스 끄고 프로세스 종료")
        stopServices(ctx)
        ctx.getSystemService(NotificationManager::class.java)?.cancelAll()
        android.os.Process.killProcess(android.os.Process.myPid())
    }
}
