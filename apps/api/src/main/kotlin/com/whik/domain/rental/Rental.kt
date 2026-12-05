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
 * UNLOCKING (잠금 해제 대기) → ACTIVE (기기가 잠금 해제 응답, 과금 시작) → ENDED (반납, 요금 확정) → PAID
 *                           → CANCELED (응답 없음·실패, 요금 없음)                              → PAYMENT_FAILED → PAID (재결제)
 * ```
 */
@Entity
@Table(name = "rentals")
class Rental private constructor(
    memberId: Long,
    deviceId: Long,
    farePolicyId: Long,
    requestedAt: Instant,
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
    var status: RentalStatus = RentalStatus.UNLOCKING
        protected set

    /** 대여를 요청한 시각 */
    @Column(nullable = false, updatable = false)
    var requestedAt: Instant = requestedAt
        protected set

    /** 기기가 잠금 해제를 응답한 시각. 과금은 여기서 시작한다. 잠금 해제 전에는 null */
    var startedAt: Instant? = null
        protected set

    var endedAt: Instant? = null
        protected set

    @Enumerated(EnumType.STRING)
    var endReason: RentalEndReason? = null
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

    /** 반납·고장 신고는 타는 중(ACTIVE)이거나 일시정지(PAUSED)일 때만. 잠금 해제 대기·끝난 대여는 거절한다 */
    fun ensureActive() {
        if (status != RentalStatus.ACTIVE && status != RentalStatus.PAUSED) throw WhikException(ErrorCode.RENTAL_NOT_ACTIVE)
    }

    /** 일시정지: 정지 구간을 열어 돌려준다 (저장은 application) */
    fun pause(
        memberId: Long,
        at: Instant,
    ): RentalPause {
        ensureOwnedBy(memberId)
        if (status != RentalStatus.ACTIVE) throw WhikException(ErrorCode.RENTAL_NOT_ACTIVE)
        status = RentalStatus.PAUSED
        return RentalPause.start(id, at)
    }

    /** 다시 타기: 열린 정지 구간을 닫는다 */
    fun resume(
        memberId: Long,
        openPause: RentalPause?,
        at: Instant,
    ) {
        ensureOwnedBy(memberId)
        if (status != RentalStatus.PAUSED) throw WhikException(ErrorCode.RENTAL_NOT_PAUSED)
        openPause?.end(at)
        status = RentalStatus.ACTIVE
    }

    /** 과금 시작 시각 (탈 수 있게 된 뒤에만 있다) */
    fun rideStartedAt(): Instant = checkNotNull(startedAt) { "잠금 해제 전 대여다" }

    /** 기기가 잠금 해제를 응답했다. 과금이 시작된다 */
    fun activate(at: Instant) {
        check(status == RentalStatus.UNLOCKING) { "잠금 해제 대기 상태가 아니다: $status" }
        status = RentalStatus.ACTIVE
        startedAt = at
    }

    /** 잠금 해제 실패·응답 없음. 요금 없이 끝낸다 */
    fun cancel(at: Instant) {
        check(status == RentalStatus.UNLOCKING) { "잠금 해제 대기 상태가 아니다: $status" }
        status = RentalStatus.CANCELED
        endedAt = at
    }

    /** 반납: 요금을 확정하고, 결제를 시작하라는 이벤트를 돌려준다. */
    fun end(
        memberId: Long,
        endedAt: Instant,
        position: GeoPoint,
        fare: Fare,
    ): RentalEnded {
        ensureOwnedBy(memberId)
        ensureActive()
        return finish(endedAt, position, fare, RentalEndReason.RETURNED)
    }

    /** 대여 중 고장 신고: 기기의 마지막 보고 위치에서 끝내고 요금은 받지 않는다 (요금 항목 모두 0원 → 결제 0원) */
    fun endByFault(
        memberId: Long,
        endedAt: Instant,
        position: GeoPoint,
    ): RentalEnded {
        ensureOwnedBy(memberId)
        ensureActive()
        return finish(endedAt, position, Fare(0, 0, 0), RentalEndReason.FAULT)
    }

    private fun finish(
        endedAt: Instant,
        position: GeoPoint,
        fare: Fare,
        reason: RentalEndReason,
    ): RentalEnded {
        this.status = RentalStatus.ENDED
        this.endedAt = endedAt
        this.endPosition = position
        this.fare = fare
        this.endReason = reason
        return RentalEnded(id, memberId, deviceId, fare.total)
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
            requestedAt: Instant,
            position: GeoPoint,
        ): Rental = Rental(memberId, deviceId, farePolicyId, requestedAt, position)
    }
}
