package com.whik.application.rental

import com.whik.domain.rental.Rental
import java.time.Instant

/** 대여 유스케이스 출력 */
class RentalResult private constructor() {
    data class Detail(
        val rentalId: Long,
        val deviceId: Long,
        val status: String,
        val requestedAt: Instant,
        val startedAt: Instant?,
        val endedAt: Instant?,
        val endReason: String?,
        val fare: Fare?,
        val payment: Payment?,
    ) {
        companion object {
            fun of(
                rental: Rental,
                payment: Payment?,
            ): Detail =
                Detail(
                    rentalId = rental.id,
                    deviceId = rental.deviceId,
                    status = rental.status.name,
                    requestedAt = rental.requestedAt,
                    startedAt = rental.startedAt,
                    endedAt = rental.endedAt,
                    endReason = rental.endReason?.name,
                    fare = rental.fare?.let { Fare(it.unlockFee, it.rideFee, it.nightSurcharge, it.passDiscount, it.discount, it.total) },
                    payment = payment,
                )
        }
    }

    /** 영수증에 보여 줄 요금 항목 */
    data class Fare(
        val unlockFee: Long,
        val rideFee: Long,
        val nightSurcharge: Long,
        val passDiscount: Long,
        val discount: Long,
        val total: Long,
    )

    /** 대여 내역에 붙는 결제 상태 */
    data class Payment(
        val paymentId: Long,
        val status: String,
        val amount: Long,
    )
}
