package com.whik.experiment.pgintx

import com.whik.application.payment.PaymentService
import com.whik.domain.rental.RentalEnded
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener
import org.springframework.transaction.support.TransactionTemplate

/**
 * 조건 C-NS: C(@Async 없는 AFTER_COMMIT 리스너)에서 결제 호출만 PROPAGATION_NOT_SUPPORTED로 감쌌다.
 *
 * AFTER_COMMIT 리스너는 커밋이 끝난 뒤 afterCompletion 단계에서 돌고, 이때 반납 트랜잭션의 EntityManager·커넥션이
 * 아직 스레드에 묶여 있다 (정리는 리스너가 끝난 뒤). C에서는 결제 서비스의 구간 트랜잭션(REQUIRED)이 이 끝난 트랜잭션에
 * 합류해 결제가 저장되지 않았다. NOT_SUPPORTED는 끝난 트랜잭션을 보류(suspend)해 스레드에서 떼어 내므로, 결제 서비스의
 * 구간이 각자 새 트랜잭션을 연다.
 *
 * Spring 문서(TransactionSynchronization#afterCommit)는 여기서 REQUIRES_NEW를 권하지만, 결제 호출 전체를 REQUIRES_NEW로
 * 감싸면 PG 호출이 새 트랜잭션 안에 들어가 조건 A와 같아진다. 구간 트랜잭션을 그대로 살리려고 NOT_SUPPORTED를 골랐다.
 *
 * 재려는 것: 보류된 반납 트랜잭션의 커넥션이 PG 응답(25초)을 기다리는 동안에도 풀에 돌아가지 않는가,
 * 반납 한 건이 커넥션을 두 개(보류된 것 + 구간마다 새로 받는 것) 쓰는가.
 */
@Component
@ConditionalOnProperty(name = [PgInTxExperimentConfig.VARIANT_PROPERTY], havingValue = "C_NS")
class SuspendingAfterCommitPaymentListener(
    private val paymentService: PaymentService,
    transactionManager: PlatformTransactionManager,
) {
    private val notSupported =
        TransactionTemplate(transactionManager).apply {
            propagationBehavior = TransactionDefinition.PROPAGATION_NOT_SUPPORTED
        }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: RentalEnded) {
        notSupported.executeWithoutResult { paymentService.payForRental(event.rentalId) }
    }
}
