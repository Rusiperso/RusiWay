package com.tmap.nda

/**
 * 과속 경고음 기준: 제한속도의 110% 를 넘어야 하는데, GPS 속도가 1km/h씩 왔다 갔다(예: 제한 30 → 34/33/34)해서
 * 기준 바로 위(34, 78 등)에서도 소리가 났음. 기준에 GPS 오차 여유 1km/h를 더해 "110% + 1km/h"를 넘어야 소리가 남. (12/20) #문제시 원복: 0.0
 */
object OverSpeedRule {
    const val GPS_MARGIN_KPH = 1.0
}
