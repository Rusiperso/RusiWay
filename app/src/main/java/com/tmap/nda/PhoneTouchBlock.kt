package com.tmap.nda

import android.content.Context
import android.view.InputDevice
import android.view.MotionEvent

/**
 * 폰 터치 잠금(2026-12-16 재억 요청): "차량 연결시 폰 화면 블랙 처리"로 폰 화면이 까맣게 가려져 있는 동안,
 * 폰 자체 터치스크린으로 들어오는 터치만 막는다. 엔미러가 차량 터치를 폰에 넣어주는 터치(가상 입력)는 그대로 통과.
 * 진짜 폰 터치스크린 = 시스템에 등록된 비가상 터치스크린 장치의 deviceId. 그 외(가상/주입)는 막지 않음.
 * 설정 키는 PREF, 블랙 처리가 실제로 켜져 있을 때(BlackScreenOverlayService.active)만 동작. #문제시 원복: 각 화면 dispatchTouchEvent의 PhoneTouchBlock 줄 제거
 */
object PhoneTouchBlock {
    const val PREF = "black_screen_touch_lock"

    @Volatile private var loggedFirst = false

    fun shouldBlock(ctx: Context, ev: MotionEvent): Boolean {
        if (!BlackScreenOverlayService.active) return false
        if (!ctx.getSharedPreferences("TmapNdaPrefs", Context.MODE_PRIVATE).getBoolean(PREF, false)) return false
        val dev = InputDevice.getDevice(ev.deviceId) ?: return false   // 등록 안 된 장치 = 주입된 터치
        val phoneTouch = !dev.isVirtual && (dev.sources and InputDevice.SOURCE_TOUCHSCREEN) == InputDevice.SOURCE_TOUCHSCREEN
        if (!loggedFirst && ev.actionMasked == MotionEvent.ACTION_DOWN) {
            loggedFirst = true
            try { NavLogger.d(ctx, "[폰터치잠금] 첫 터치 deviceId=${ev.deviceId} 이름=${dev.name} 가상=${dev.isVirtual} → ${if (phoneTouch) "막음" else "통과"}") } catch (_: Throwable) {}
        }
        return phoneTouch
    }
}
