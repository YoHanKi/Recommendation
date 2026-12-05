package com.whik.presentation.rental

import com.whik.application.rental.RentalResult
import java.time.Instant

/** 대여 API 응답 */
class RentalResponse private constructor() {
    data class Detail(
        val rentalId: Long,
        val deviceId: Long,
        val status: String,
        val startedAt: Instant,
        val endedAt: Instant?,
        val fare: Fare?,
        val payment: Payment?,
    ) {
        companion object {
            fun from(r: RentalResult.Detail): Detail =
                Detail(r.rentalId, r.deviceId, r.status, r.startedAt, r.endedAt, r.fare?.let(Fare::from), r.payment?.let(Payment::from))
        }
    }

    data class Fare(
        val unlockFee: Long,
        val rideFee: Long,
        val nightSurcharge: Long,
        val total: Long,
    ) {
        companion object {
            fun from(f: RentalResult.Fare): Fare = Fare(f.unlockFee, f.rideFee, f.nightSurcharge, f.total)
        }
    }

    data class Payment(
        val paymentId: Long,
        val status: String,
        val amount: Long,
    ) {
        companion object {
            fun from(p: RentalResult.Payment): Payment = Payment(p.paymentId, p.status, p.amount)
        }
    }
}
