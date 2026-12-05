package com.whik.domain.payment

import com.whik.domain.rental.Rental

/**
 * 결제 결과를 대여 상태에 맞춘다. 결제·대여 두 도메인을 보는 규칙이라 정책 object로 둔다.
 * - 승인 → 대여 PAID
 * - 실패 → 대여 PAYMENT_FAILED (미납: 새 대여를 막고 재결제를 기다린다)
 * - 그 외(진행 중, 결과 모름, 대기) → 그대로
 * 취소(환불)는 대여 상태를 바꾸지 않는다.
 */
object RentalSettlement {
    fun reflect(
        payment: Payment,
        rental: Rental,
    ) {
        require(payment.rentalId == rental.id) { "다른 대여의 결제다" }
        when (payment.status) {
            PaymentStatus.APPROVED -> rental.markPaid()
            PaymentStatus.FAILED -> rental.markPaymentFailed()
            else -> Unit
        }
    }
}
