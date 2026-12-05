package com.whik.domain.pricing

import jakarta.persistence.Column
import jakarta.persistence.Embeddable

/**
 * 확정된 요금 항목. 영수증에 그대로 보여 줄 수 있게 합계뿐 아니라 항목별로 남긴다. 금액은 원 단위 Long.
 */
@Embeddable
class Fare(
    unlockFee: Long,
    rideFee: Long,
    nightSurcharge: Long,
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

    @Column(name = "fare_total")
    var total: Long = unlockFee + rideFee + nightSurcharge
        protected set

    override fun equals(other: Any?): Boolean =
        other is Fare && other.unlockFee == unlockFee && other.rideFee == rideFee && other.nightSurcharge == nightSurcharge

    override fun hashCode(): Int = listOf(unlockFee, rideFee, nightSurcharge).hashCode()

    override fun toString(): String = "Fare(unlock=$unlockFee, ride=$rideFee, night=$nightSurcharge, total=$total)"
}
