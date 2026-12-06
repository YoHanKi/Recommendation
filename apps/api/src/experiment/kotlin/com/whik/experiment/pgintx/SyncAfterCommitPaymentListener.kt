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
 * 실제로 리스너는 커밋 뒤 afterCompletion 단계(자원 정리 전)에서 돌고, 결제 서비스의 구간 트랜잭션(REQUIRED)이 이미 끝난
 * 반납 트랜잭션에 합류한다. 그 결과 결제가 저장되지 않고 예외는 로그로만 남는다 (EXP-02 문서 참고).
 * 결제 호출을 PROPAGATION_NOT_SUPPORTED로 감싼 조건은 C-NS([SuspendingAfterCommitPaymentListener]).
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
