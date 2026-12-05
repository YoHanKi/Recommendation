package com.whik.presentation.payment

import com.whik.application.payment.PaymentResult
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.Size

data class CancelPaymentRequest(
    @field:Positive val amount: Long?,
    @field:NotBlank @field:Size(max = 200) val reason: String,
)

data class PaymentResponse(
    val paymentId: Long,
    val rentalId: Long,
    val status: String,
    val amount: Long,
    val balanceAmount: Long,
    val pgProvider: String?,
    val failureCode: String?,
) {
    companion object {
        fun from(r: PaymentResult): PaymentResponse =
            PaymentResponse(r.paymentId, r.rentalId, r.status, r.amount, r.balanceAmount, r.pgProvider, r.failureCode)
    }
}
