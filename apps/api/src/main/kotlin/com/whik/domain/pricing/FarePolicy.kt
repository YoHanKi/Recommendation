package com.whik.domain.pricing

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/**
 * 요금 정책. 바꿀 때는 행을 고치지 않고 새 시행 시각으로 새 행을 넣는다.
 * 대여는 시작할 때의 정책 ID를 고정해, 대여 중 정책이 바뀌어도 시작 시점 정책으로 계산한다.
 */
@Entity
@Table(name = "fare_policies")
class FarePolicy(
    unlockFee: Long,
    perMinuteFee: Long,
    nightSurchargePercent: Int,
    effectiveFrom: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, updatable = false)
    var unlockFee: Long = unlockFee
        protected set

    @Column(nullable = false, updatable = false)
    var perMinuteFee: Long = perMinuteFee
        protected set

    @Column(nullable = false, updatable = false)
    var nightSurchargePercent: Int = nightSurchargePercent
        protected set

    @Column(nullable = false, updatable = false)
    var effectiveFrom: Instant = effectiveFrom
        protected set
}
