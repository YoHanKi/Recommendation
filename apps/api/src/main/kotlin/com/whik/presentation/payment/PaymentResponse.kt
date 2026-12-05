package com.whik.presentation.payment

import com.whik.application.payment.PaymentResult

/** 결제 API 응답 */
class PaymentResponse private constructor() {
    data class Detail(
        val paymentId: Long,
        val rentalId: Long,
        val status: String,
        val amount: Long,
        val balanceAmount: Long,
        val pgProvider: String?,
        val failureCode: String?,
    ) {
        companion object {
            fun from(r: PaymentResult.Detail): Detail =
                Detail(r.paymentId, r.rentalId, r.status, r.amount, r.balanceAmount, r.pgProvider, r.failureCode)
        }
    }
}
