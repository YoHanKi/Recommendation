package com.whik.domain.zone

import com.whik.domain.common.GeoPoint
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException

/**
 * 반납 위치 규칙: 어떤 운영 구역 안에 있고, 어떤 주차 금지 구역 안에도 없어야 한다.
 * 운영 구역 밖이 먼저다 (밖이면 주차 금지 여부와 관계없이 반납 불가).
 */
object ReturnZonePolicy {
    /** [candidates]는 bbox로 거른 후보. 여기서 다각형으로 정밀 판정한다 */
    fun verdict(
        position: GeoPoint,
        candidates: List<Zone>,
    ): ReturnVerdict {
        val containing = candidates.filter { it.contains(position) }.map { it.type }.toSet()
        return when {
            ZoneType.OPERATION_AREA !in containing -> ReturnVerdict.OUTSIDE_SERVICE_AREA
            ZoneType.NO_PARKING in containing -> ReturnVerdict.IN_NO_PARKING_ZONE
            else -> ReturnVerdict.ALLOWED
        }
    }

    fun check(
        position: GeoPoint,
        candidates: List<Zone>,
    ) {
        when (verdict(position, candidates)) {
            ReturnVerdict.ALLOWED -> Unit
            ReturnVerdict.OUTSIDE_SERVICE_AREA -> throw WhikException(ErrorCode.RETURN_OUTSIDE_SERVICE_AREA)
            ReturnVerdict.IN_NO_PARKING_ZONE -> throw WhikException(ErrorCode.RETURN_IN_NO_PARKING_ZONE)
        }
    }
}
