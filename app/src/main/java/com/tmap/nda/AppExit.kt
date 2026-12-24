package com.tmap.nda

import android.app.NotificationManager
import android.content.Context
import android.content.Intent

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
