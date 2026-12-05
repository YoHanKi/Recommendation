package com.whik.domain.common

import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import kotlin.math.cos

/**
 * 위경도 사각형. 인덱스 범위 검색으로 후보를 줄이는 데 쓴다 (주변 기기 반경, 구역 bbox, 지도 화면).
 */
data class GeoBounds(
    val minLatitude: Double,
    val maxLatitude: Double,
    val minLongitude: Double,
    val maxLongitude: Double,
) {
    companion object {
        /** 지도 화면 한 번에 읽을 수 있는 최대 범위 (위도·경도 각각). 서울 전체가 약 0.3도 × 0.4도 */
        const val MAX_VIEWPORT_DEGREES = 0.5

        /** 앱 지도 화면 범위. 최소가 최대보다 크거나 너무 넓으면 거절한다 */
        fun viewport(
            minLatitude: Double,
            maxLatitude: Double,
            minLongitude: Double,
            maxLongitude: Double,
        ): GeoBounds {
            if (minLatitude > maxLatitude || minLongitude > maxLongitude) throw WhikException(ErrorCode.INVALID_REQUEST, "화면 범위의 최소가 최대보다 크다")
            if (maxLatitude - minLatitude > MAX_VIEWPORT_DEGREES || maxLongitude - minLongitude > MAX_VIEWPORT_DEGREES) {
                throw WhikException(ErrorCode.INVALID_REQUEST, "화면 범위가 너무 넓다")
            }
            return GeoBounds(minLatitude, maxLatitude, minLongitude, maxLongitude)
        }

        /** 중심에서 반경을 감싸는 사각형. 사각형 모서리는 원 밖이므로 후보는 실제 거리로 한 번 더 거른다. */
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
