package com.whik.domain.common

import kotlin.math.cos

/**
 * 중심에서 반경을 감싸는 위경도 사각형. 인덱스 범위 검색으로 후보를 줄이는 데 쓴다.
 * 사각형 모서리는 원 밖이므로, 후보는 실제 거리로 한 번 더 거른다.
 */
data class GeoBounds(
    val minLatitude: Double,
    val maxLatitude: Double,
    val minLongitude: Double,
    val maxLongitude: Double,
) {
    companion object {
        /** 경도 1도의 길이는 위도에 따라 cos(위도)배로 줄어들어, 경도 범위는 위도로 보정한다. 극지방·날짜변경선은 다루지 않는다. */
        fun around(
            center: GeoPoint,
            radiusMeters: Double,
        ): GeoBounds {
            val latDelta = Math.toDegrees(radiusMeters / GeoPoint.EARTH_RADIUS_METERS)
            val lngDelta = Math.toDegrees(radiusMeters / (GeoPoint.EARTH_RADIUS_METERS * cos(Math.toRadians(center.latitude))))
            return GeoBounds(
                center.latitude - latDelta,
                center.latitude + latDelta,
                center.longitude - lngDelta,
                center.longitude + lngDelta,
            )
        }
    }
}
