package com.whik.domain.rental

import com.whik.domain.common.GeoPoint
import com.whik.domain.pricing.Fare
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import jakarta.persistence.AttributeOverride
import jakarta.persistence.AttributeOverrides
import jakarta.persistence.Column
import jakarta.persistence.Embedded
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/**
 * 대여 한 건.
 *
 * ```
 * ACTIVE → ENDED (반납, 요금 확정) → PAID
 *                                  → PAYMENT_FAILED → PAID (재결제)
 * ```
 */
@Entity
@Table(name = "rentals")
class Rental private constructor(
    memberId: Long,
    deviceId: Long,
    farePolicyId: Long,
    startedAt: Instant,
    startPosition: GeoPoint,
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

    @Column(nullable = false, updatable = false)
    var farePolicyId: Long = farePolicyId
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: RentalStatus = RentalStatus.ACTIVE
        protected set

    @Column(nullable = false, updatable = false)
    var startedAt: Instant = startedAt
        protected set

    var endedAt: Instant? = null
        protected set

    @Embedded
    @AttributeOverrides(
        AttributeOverride(name = "latitude", column = Column(name = "start_latitude", nullable = false)),
        AttributeOverride(name = "longitude", column = Column(name = "start_longitude", nullable = false)),
    )
    var startPosition: GeoPoint = startPosition
        protected set

    @Embedded
    @AttributeOverrides(
        AttributeOverride(name = "latitude", column = Column(name = "end_latitude")),
        AttributeOverride(name = "longitude", column = Column(name = "end_longitude")),
    )
    var endPosition: GeoPoint? = null
        protected set

    /** 반납 때 확정한다. 그 전에는 null */
    @Embedded
    var fare: Fare? = null
        protected set

    fun isOwnedBy(memberId: Long): Boolean = this.memberId == memberId

    /** 남의 대여는 존재 자체를 알리지 않으려고 "찾을 수 없음"으로 다룬다. */
    fun ensureOwnedBy(memberId: Long) {
        if (!isOwnedBy(memberId)) throw WhikException(ErrorCode.RENTAL_NOT_FOUND)
    }

    /** 반납: 요금을 확정하고, 결제를 시작하라는 이벤트를 돌려준다. */
    fun end(
        memberId: Long,
        endedAt: Instant,
        position: GeoPoint,
        fare: Fare,
    ): RentalEnded {
        ensureOwnedBy(memberId)
        if (status != RentalStatus.ACTIVE) throw WhikException(ErrorCode.RENTAL_NOT_ACTIVE)
        this.status = RentalStatus.ENDED
        this.endedAt = endedAt
        this.endPosition = position
        this.fare = fare
        return RentalEnded(id, this.memberId, fare.total)
    }

    /** 결제할 금액 (반납해서 요금이 확정된 뒤에만) */
    fun payableAmount(): Long = checkNotNull(fare) { "요금이 확정되지 않은 대여다" }.total

    /** 같은 결과를 두 번 반영해도 된다 (결제 이벤트와 누락 스캔이 겹칠 수 있다). */
    fun markPaid() {
        if (status == RentalStatus.PAID) return
        check(status == RentalStatus.ENDED || status == RentalStatus.PAYMENT_FAILED) { "결제 대기 상태가 아니다: $status" }
        status = RentalStatus.PAID
    }

    fun markPaymentFailed() {
        if (status == RentalStatus.PAYMENT_FAILED) return
        check(status == RentalStatus.ENDED) { "결제 대기 상태가 아니다: $status" }
        status = RentalStatus.PAYMENT_FAILED
    }

    companion object {
        fun start(
            memberId: Long,
            deviceId: Long,
            farePolicyId: Long,
            at: Instant,
            position: GeoPoint,
        ): Rental = Rental(memberId, deviceId, farePolicyId, at, position)
    }
}
