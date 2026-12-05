package com.whik.domain.penalty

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
 * 대여 한 건에 대한 위반 기록 (관리자가 남긴다). 반복되면 이용 정지의 근거가 된다.
 * 금액은 기록만 하고 청구는 결제 작업 때 연결한다 (사용자 결정).
 */
@Entity
@Table(name = "penalties")
class Penalty private constructor(
    memberId: Long,
    rentalId: Long,
    type: PenaltyType,
    feeAmount: Long,
    note: String?,
    createdAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, updatable = false)
    var memberId: Long = memberId
        protected set

    @Column(nullable = false, updatable = false)
    var rentalId: Long = rentalId
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    var type: PenaltyType = type
        protected set

    @Column(nullable = false, updatable = false)
    var feeAmount: Long = feeAmount
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var feeStatus: PenaltyFeeStatus = if (feeAmount > 0) PenaltyFeeStatus.UNBILLED else PenaltyFeeStatus.NONE
        protected set

    /** 관리자 메모. 이용자 개인정보를 적지 않는다 */
    @Column(updatable = false)
    var note: String? = note
        protected set

    @Column(nullable = false, updatable = false)
    var createdAt: Instant = createdAt
        protected set

    companion object {
        fun of(
            memberId: Long,
            rentalId: Long,
            type: PenaltyType,
            feeAmount: Long,
            note: String?,
            at: Instant,
        ): Penalty {
            require(feeAmount >= 0) { "금액이 음수다" }
            return Penalty(memberId, rentalId, type, feeAmount, note?.take(200), at)
        }
    }
}
