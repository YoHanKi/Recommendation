package com.whik.domain.telemetry

import com.whik.domain.common.GeoPoint
import jakarta.persistence.Column
import jakarta.persistence.Embedded
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/**
 * 기기가 보낸 위치·배터리 보고 원본. 기기 상태에 반영됐는지와 관계없이 모두 남긴다.
 *
 * @property reportedAt 기기가 측정한 시각
 * @property receivedAt 서버가 받은 시각. 둘의 차이로 지연·순서 뒤바뀜을 관찰한다
 */
@Entity
@Table(name = "location_reports")
class LocationReport private constructor(
    deviceId: Long,
    position: GeoPoint,
    batteryLevel: Int,
    reportedAt: Instant,
    receivedAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, updatable = false)
    var deviceId: Long = deviceId
        protected set

    @Embedded
    var position: GeoPoint = position
        protected set

    @Column(nullable = false, updatable = false)
    var batteryLevel: Int = batteryLevel
        protected set

    @Column(nullable = false, updatable = false)
    var reportedAt: Instant = reportedAt
        protected set

    @Column(nullable = false, updatable = false)
    var receivedAt: Instant = receivedAt
        protected set

    companion object {
        /** 위치정보 이용·제공사실 확인자료 보존 기간 (위치정보법, 6개월 이상). 지나면 파기한다 */
        val RETENTION: java.time.Duration = java.time.Duration.ofDays(180)

        fun of(
            deviceId: Long,
            position: GeoPoint,
            batteryLevel: Int,
            reportedAt: Instant,
            receivedAt: Instant,
        ): LocationReport = LocationReport(deviceId, position, batteryLevel, reportedAt, receivedAt)
    }
}
