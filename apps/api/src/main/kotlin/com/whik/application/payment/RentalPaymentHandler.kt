package com.whik.application.payment

import com.whik.domain.rental.RentalEnded
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/**
 * 반납 → 결제를 잇는 입구. 컨트롤러처럼 서비스 메서드 한 번만 부른다.
 *
 * - AFTER_COMMIT: 반납이 커밋된 뒤에만 결제한다 (반납이 롤백됐는데 결제가 나가면 안 된다)
 * - @Async: 반납 응답이 PG 응답(최대 30초)을 기다리지 않게 한다
 * 커밋 직후 서버가 죽으면 이 이벤트는 사라진다. 그 경우는 PaymentScheduler의 누락 스캔이 메운다.
 */
@Component
class RentalPaymentHandler(
    private val paymentService: PaymentService,
) {
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: RentalEnded) {
        paymentService.payForRental(event.rentalId)
    }
}
