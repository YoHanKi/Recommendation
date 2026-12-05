package com.whik.domain.pricing

import jakarta.persistence.Column
import jakarta.persistence.Embeddable

/**
 * 확정된 요금 항목. 영수증에 그대로 보여 줄 수 있게 합계뿐 아니라 항목별로 남긴다. 금액은 원 단위 Long.
 *
 * total = 잠금 해제 + 주행 + 야간 할증 − 이용권 할인 − 쿠폰 할인. 결제는 total로 한다.
 * 할인 순서는 이용권 먼저, 남은 금액에 쿠폰 (사용자 결정).
 */
@Embeddable
class Fare(
    unlockFee: Long,
    rideFee: Long,
    nightSurcharge: Long,
    discount: Long = 0,
    passDiscount: Long = 0,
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

    /** 이용권 할인액 */
    @Column(name = "fare_pass_discount")
    var passDiscount: Long = passDiscount
        protected set

    /** 쿠폰 할인액 */
    @Column(name = "fare_discount")
    var discount: Long = discount
        protected set

    @Column(name = "fare_total")
    var total: Long = unlockFee + rideFee + nightSurcharge - passDiscount - discount
        protected set

    init {
        require(passDiscount >= 0 && discount >= 0 && passDiscount + discount <= subtotal()) { "할인 합계는 0 이상, 할인 전 요금 이하여야 한다" }
    }

    /** 할인 전 요금 */
    fun subtotal(): Long = unlockFee + rideFee + nightSurcharge

    /** 쿠폰을 적용할 금액: 이용권 할인 뒤 남은 금액 */
    fun afterPass(): Long = subtotal() - passDiscount

    fun withPassDiscount(amount: Long): Fare = Fare(unlockFee, rideFee, nightSurcharge, discount, amount)

    fun withDiscount(amount: Long): Fare = Fare(unlockFee, rideFee, nightSurcharge, amount, passDiscount)

    override fun equals(other: Any?): Boolean =
        other is Fare && other.unlockFee == unlockFee && other.rideFee == rideFee && other.nightSurcharge == nightSurcharge &&
            other.discount == discount && other.passDiscount == passDiscount

    override fun hashCode(): Int = listOf(unlockFee, rideFee, nightSurcharge, discount, passDiscount).hashCode()

    override fun toString(): String =
        "Fare(unlock=$unlockFee, ride=$rideFee, night=$nightSurcharge, pass=-$passDiscount, coupon=-$discount, total=$total)"
}
