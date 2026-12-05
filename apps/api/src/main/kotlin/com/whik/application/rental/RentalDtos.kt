package com.whik.application.rental

import com.whik.domain.rental.Rental
import java.time.Instant

data class RentalResult(
    val rentalId: Long,
    val deviceId: Long,
    val status: String,
    val startedAt: Instant,
    val endedAt: Instant?,
    val fare: FareResult?,
    val payment: RentalPaymentResult?,
) {
    companion object {
        fun of(
            rental: Rental,
            payment: RentalPaymentResult?,
        ): RentalResult =
            RentalResult(
                rentalId = rental.id,
                deviceId = rental.deviceId,
                status = rental.status.name,
                startedAt = rental.startedAt,
                endedAt = rental.endedAt,
                fare = rental.fare?.let { FareResult(it.unlockFee, it.rideFee, it.nightSurcharge, it.total) },
                payment = payment,
            )
    }
}

/** 영수증에 보여 줄 요금 항목 */
data class FareResult(
    val unlockFee: Long,
    val rideFee: Long,
    val nightSurcharge: Long,
    val total: Long,
)

/** 대여 내역에 붙는 결제 상태 */
data class RentalPaymentResult(
    val paymentId: Long,
    val status: String,
    val amount: Long,
)
