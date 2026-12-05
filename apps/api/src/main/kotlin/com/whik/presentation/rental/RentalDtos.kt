package com.whik.presentation.rental

import com.whik.application.rental.FareResult
import com.whik.application.rental.RentalPaymentResult
import com.whik.application.rental.RentalResult
import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.NotNull
import java.time.Instant

data class RentRequest(
    @field:NotNull val deviceId: Long?,
)

/** 반납 위치는 앱이 기기 옆에서 보낸다. 기기 보고 위치와 대조하는 일은 지오펜스 기능(MVP 이후)에서 한다. */
data class ReturnRequest(
    @field:NotNull @field:DecimalMin("-90") @field:DecimalMax("90") val latitude: Double?,
    @field:NotNull @field:DecimalMin("-180") @field:DecimalMax("180") val longitude: Double?,
)

data class RentalResponse(
    val rentalId: Long,
    val deviceId: Long,
    val status: String,
    val startedAt: Instant,
    val endedAt: Instant?,
    val fare: FareResponse?,
    val payment: RentalPaymentResponse?,
) {
    companion object {
        fun from(r: RentalResult): RentalResponse =
            RentalResponse(
                r.rentalId,
                r.deviceId,
                r.status,
                r.startedAt,
                r.endedAt,
                r.fare?.let(FareResponse::from),
                r.payment?.let(RentalPaymentResponse::from),
            )
    }
}

data class FareResponse(
    val unlockFee: Long,
    val rideFee: Long,
    val nightSurcharge: Long,
    val total: Long,
) {
    companion object {
        fun from(f: FareResult): FareResponse = FareResponse(f.unlockFee, f.rideFee, f.nightSurcharge, f.total)
    }
}

data class RentalPaymentResponse(
    val paymentId: Long,
    val status: String,
    val amount: Long,
) {
    companion object {
        fun from(p: RentalPaymentResult): RentalPaymentResponse = RentalPaymentResponse(p.paymentId, p.status, p.amount)
    }
}
