package com.whik.domain.rental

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
import java.time.Duration
import java.time.Instant

/** 기기 예약: [HOLD] 동안 무료로 잡아 둔다. 회원당 하나 */
@Entity
@Table(name = "reservations")
class Reservation private constructor(
    memberId: Long,
    deviceId: Long,
    reservedAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, updatable = false)
    var memberId: Long = memberId
        protected set

    @Column(nullable = false, updatable = false)
    var deviceId: Long = deviceId
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: ReservationStatus = ReservationStatus.ACTIVE
        protected set

    @Column(nullable = false, updatable = false)
    var reservedAt: Instant = reservedAt
        protected set

    @Column(nullable = false, updatable = false)
    var expiresAt: Instant = reservedAt.plus(HOLD)
        protected set

    var endedAt: Instant? = null
        protected set

    /** 아직 유효한가: 상태가 ACTIVE여도 시간이 지났으면 유효하지 않다 (만료 배치를 기다리지 않는다) */
    fun isHoldingAt(at: Instant): Boolean = status == ReservationStatus.ACTIVE && at.isBefore(expiresAt)

    /** 새로 예약하기 전: 아직 유효하면 거절, 시간이 지났으면 여기서 만료시킨다 (회원의 ACTIVE 예약이 둘이 되지 않게) */
    fun lapse(at: Instant) {
        if (isHoldingAt(at)) throw WhikException(ErrorCode.RESERVATION_EXISTS)
        expire(at)
    }

    fun use(at: Instant) = finish(ReservationStatus.USED, at)

    fun expire(at: Instant) = finish(ReservationStatus.EXPIRED, at)

    /** 남의 예약은 없는 것으로 다룬다 */
    fun cancel(
        memberId: Long,
        at: Instant,
    ) {
        if (this.memberId != memberId || status != ReservationStatus.ACTIVE) throw WhikException(ErrorCode.RESERVATION_NOT_FOUND)
        finish(ReservationStatus.CANCELED, at)
    }

    private fun finish(
        status: ReservationStatus,
        at: Instant,
    ) {
        check(this.status == ReservationStatus.ACTIVE) { "끝난 예약이다: ${this.status}" }
        this.status = status
        endedAt = at
    }

    companion object {
        /** 무료로 잡아 두는 시간 (Lime 기준 10분, 가정값) */
        val HOLD: Duration = Duration.ofMinutes(10)

        fun reserve(
            memberId: Long,
            deviceId: Long,
            at: Instant,
        ): Reservation = Reservation(memberId, deviceId, at)
    }
}
