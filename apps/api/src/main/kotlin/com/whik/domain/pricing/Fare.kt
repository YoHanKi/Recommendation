package com.whik.domain.pricing

import jakarta.persistence.Column
import jakarta.persistence.Embeddable

/**
 * 확정된 요금 항목. 영수증에 그대로 보여 줄 수 있게 합계뿐 아니라 항목별로 남긴다. 금액은 원 단위 Long.
 *
 * total = 잠금 해제 + 주행 + 야간 할증 − 할인. 결제는 total로 한다.
 */
@Embeddable
class Fare(
    unlockFee: Long,
    rideFee: Long,
    nightSurcharge: Long,
    discount: Long = 0,
) {
    @Column(name = "fare_unlock_fee")
    var unlockFee: Long = unlockFee
        protected set

    @Column(name = "fare_ride_fee")
    var rideFee: Long = rideFee
        protected set

    @Column(name = "fare_night_surcharge")
    var nightSurcharge: Long = nightSurcharge
        protected set

    /** 쿠폰 할인액 */
    @Column(name = "fare_discount")
    var discount: Long = discount
        protected set

    @Column(name = "fare_total")
    var total: Long = unlockFee + rideFee + nightSurcharge - discount
        protected set

    init {
        require(discount in 0..subtotal()) { "할인액은 0 이상, 할인 전 요금 이하여야 한다" }
    }

    /** 할인 전 요금 */
    fun subtotal(): Long = unlockFee + rideFee + nightSurcharge

    fun withDiscount(amount: Long): Fare = Fare(unlockFee, rideFee, nightSurcharge, amount)

    override fun equals(other: Any?): Boolean =
        other is Fare && other.unlockFee == unlockFee && other.rideFee == rideFee && other.nightSurcharge == nightSurcharge && other.discount == discount

    override fun hashCode(): Int = listOf(unlockFee, rideFee, nightSurcharge, discount).hashCode()

    override fun toString(): String = "Fare(unlock=$unlockFee, ride=$rideFee, night=$nightSurcharge, discount=$discount, total=$total)"
}
