package com.whik.domain.zone

import com.whik.domain.common.GeoPoint

/** 위치의 제한 속도: 들어가 있는 감속 구역 중 가장 낮은 제한. 감속 구역 밖이면 null (제한 없음) */
object SpeedZonePolicy {
    fun limitAt(
        position: GeoPoint,
        candidates: List<Zone>,
    ): Int? =
        candidates
            .filter { it.type == ZoneType.SLOW_DOWN && it.contains(position) }
            .mapNotNull { it.speedLimitKmh }
            .minOrNull()
}
