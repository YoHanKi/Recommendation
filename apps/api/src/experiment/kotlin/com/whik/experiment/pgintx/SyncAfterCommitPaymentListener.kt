package com.whik.experiment.pgintx

import com.whik.application.payment.PaymentService
import com.whik.domain.rental.RentalEnded
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/**
 * 조건 C: 운영 처리기(RentalPaymentHandler)에서 @Async만 뺀 것. 반납 트랜잭션이 커밋된 뒤 같은 요청 스레드에서 결제를 부른다.
 *
 * Spring 문서(TransactionSynchronization#afterCommit)는 이 시점에 "트랜잭션 자원이 아직 활성 상태일 수 있다"고 경고한다.
 * 커밋은 끝났지만 EntityManager와 커넥션이 아직 스레드에 묶여 있다면, PG 응답을 기다리는 동안 커넥션을 쥐고 있게 된다.
 * 실제로 그런지가 이 조건에서 재려는 것이다 (미검증).
 */
@Component
@ConditionalOnProperty(name = [PgInTxExperimentConfig.VARIANT_PROPERTY], havingValue = "C")
class SyncAfterCommitPaymentListener(
    private val paymentService: PaymentService,
) {
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: RentalEnded) {
        paymentService.payForRental(event.rentalId)
    }
}
