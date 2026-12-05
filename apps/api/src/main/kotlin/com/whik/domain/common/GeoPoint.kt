package com.whik.domain.common

import jakarta.persistence.Column
import jakarta.persistence.Embeddable
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 위경도 좌표 (WGS84). 기기·대여·위치 보고 세 도메인이 써서 domain.common에 둔다.
 * JPA가 필드를 채우므로 data class 대신 일반 클래스에 equals/hashCode를 직접 둔다.
 */
@Embeddable
class GeoPoint(
    latitude: Double,
    longitude: Double,
) {
    @Column(nullable = false)
    var latitude: Double = latitude
        protected set

    @Column(nullable = false)
    var longitude: Double = longitude
        protected set

    init {
        require(latitude in -90.0..90.0) { "위도 범위 밖" }
        require(longitude in -180.0..180.0) { "경도 범위 밖" }
    }

    /** 두 점 사이의 구면 거리 (Haversine). 수 km 안에서는 오차가 0.5% 이내다. */
    fun distanceMetersTo(other: GeoPoint): Double {
        val dLat = Math.toRadians(other.latitude - latitude)
        val dLng = Math.toRadians(other.longitude - longitude)
        val a = sin(dLat / 2).let { it * it } +
            cos(Math.toRadians(latitude)) * cos(Math.toRadians(other.latitude)) * sin(dLng / 2).let { it * it }
        return 2 * EARTH_RADIUS_METERS * asin(sqrt(a))
    }

    override fun equals(other: Any?): Boolean = other is GeoPoint && other.latitude == latitude && other.longitude == longitude

    override fun hashCode(): Int = 31 * latitude.hashCode() + longitude.hashCode()

    override fun toString(): String = "GeoPoint($latitude, $longitude)"

    companion object {
        const val EARTH_RADIUS_METERS = 6_371_008.8
    }
}
