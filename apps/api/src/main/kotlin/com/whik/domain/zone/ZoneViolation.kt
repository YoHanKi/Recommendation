package com.whik.domain.zone

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 대여 중 운행 금지 구역에 들어간 기록. 나오면 닫는다. 패널티(NO_RIDING_ZONE)를 줄 때 근거가 된다 */
@Entity
@Table(name = "zone_violations")
class ZoneViolation private constructor(
    rentalId: Long,
    deviceId: Long,
    zoneId: Long,
    enteredAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, updatable = false)
    var rentalId: Long = rentalId
        protected set

    @Column(nullable = false, updatable = false)
    var deviceId: Long = deviceId
        protected set

    @Column(nullable = false, updatable = false)
    var zoneId: Long = zoneId
        protected set

    @Column(nullable = false, updatable = false)
    var enteredAt: Instant = enteredAt
        protected set

    var exitedAt: Instant? = null
        protected set

    /** 오래 머물러 감속시켰는가 */
    @Column(nullable = false)
    var slowedDown: Boolean = false
        protected set

    fun isOpen(): Boolean = exitedAt == null

    fun close(at: Instant) {
        if (isOpen()) exitedAt = at
    }

    fun markSlowedDown() {
        slowedDown = true
    }

    companion object {
        fun enter(
            rentalId: Long,
            deviceId: Long,
            zoneId: Long,
            at: Instant,
        ): ZoneViolation = ZoneViolation(rentalId, deviceId, zoneId, at)
    }
}
