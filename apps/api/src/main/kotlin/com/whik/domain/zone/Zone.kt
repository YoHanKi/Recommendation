package com.whik.domain.zone

import com.whik.domain.common.GeoPoint
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/**
 * 지오펜스 구역. 다각형과 함께 감싸는 사각형(bbox)을 컬럼으로 두어 DB가 후보를 거르게 한다.
 * 지우지 않고 비활성화한다 (언제 어떤 구역이 있었는지 남긴다).
 */
@Entity
@Table(name = "zones")
class Zone private constructor(
    name: String,
    type: ZoneType,
    polygon: GeoPolygon,
    speedLimitKmh: Int?,
    createdAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false)
    var name: String = name
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    var type: ZoneType = type
        protected set

    @Column(nullable = false)
    var polygon: GeoPolygon = polygon
        protected set

    @Column(name = "min_lat", nullable = false)
    var minLatitude: Double = polygon.bounds().minLatitude
        protected set

    @Column(name = "max_lat", nullable = false)
    var maxLatitude: Double = polygon.bounds().maxLatitude
        protected set

    @Column(name = "min_lng", nullable = false)
    var minLongitude: Double = polygon.bounds().minLongitude
        protected set

    @Column(name = "max_lng", nullable = false)
    var maxLongitude: Double = polygon.bounds().maxLongitude
        protected set

    var speedLimitKmh: Int? = speedLimitKmh
        protected set

    @Column(nullable = false)
    var active: Boolean = true
        protected set

    @Column(nullable = false, updatable = false)
    var createdAt: Instant = createdAt
        protected set

    var deactivatedAt: Instant? = null
        protected set

    fun contains(point: GeoPoint): Boolean = active && polygon.contains(point)

    fun deactivate(at: Instant) {
        if (!active) return
        active = false
        deactivatedAt = at
    }

    companion object {
        fun create(
            name: String,
            type: ZoneType,
            polygon: GeoPolygon,
            speedLimitKmh: Int?,
            at: Instant,
        ): Zone {
            require(name.isNotBlank()) { "구역 이름이 비어 있다" }
            // 요청 형식만으로는 거를 수 없는 규칙이라 require(500)가 아니라 비즈니스 예외(400)로 알린다
            if (type == ZoneType.SLOW_DOWN && (speedLimitKmh == null || speedLimitKmh <= 0)) {
                throw WhikException(ErrorCode.INVALID_REQUEST, "감속 구역에는 제한 속도가 필요하다")
            }
            return Zone(name, type, polygon, speedLimitKmh.takeIf { type == ZoneType.SLOW_DOWN }, at)
        }
    }
}
