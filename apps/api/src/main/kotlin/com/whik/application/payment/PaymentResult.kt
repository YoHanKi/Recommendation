package com.whik.application.payment

import com.whik.domain.payment.Payment

/** 결제 유스케이스 출력 */
class PaymentResult private constructor() {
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
            fun from(payment: Payment): Detail =
                Detail(
                    paymentId = payment.id,
                    rentalId = payment.rentalId,
                    status = payment.status.name,
                    amount = payment.amount,
                    balanceAmount = payment.balanceAmount,
                    pgProvider = payment.pgProvider?.name,
                    failureCode = payment.failureCode,
                )
        }
    }
}
