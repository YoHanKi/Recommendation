package com.whik.application.payment

import com.whik.domain.payment.CancelAttempt
import com.whik.domain.payment.PaymentGatewayResolver
import com.whik.domain.payment.PaymentRepository
import com.whik.domain.payment.PgResult
import com.whik.domain.payment.PgTransactionRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import com.whik.support.tx.TransactionRunner
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Clock

/**
 * 망취소를 보내고 결과를 기록한다. 승인 응답(PaymentService)과 대사 조회(PaymentReconcileService) 두 경로가 같이 쓴다.
 *
 * 망취소 준비([com.whik.domain.payment.Payment.beginNetCancel])는 부르는 쪽이 결과 반영과 같은 트랜잭션에서 해 둔다
 * (금액 불일치 FAILED와 망취소 요청 기록이 함께 커밋되게). 이 컴포넌트는 트랜잭션 밖에서 불러야 한다:
 * PG 호출은 트랜잭션 밖에서 하고, 결과 기록 구간만 직접 연다.
 */
@Component
class NetCancelSender(
    private val paymentRepository: PaymentRepository,
    private val pgTransactionRepository: PgTransactionRepository,
    private val gatewayResolver: PaymentGatewayResolver,
    private val tx: TransactionRunner,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun send(
        paymentId: Long,
        attempt: CancelAttempt,
    ) {
        val result = gatewayResolver.resolve(attempt.provider).cancel(attempt.request)
        tx.write {
            val payment = paymentRepository.findById(paymentId) ?: throw WhikException(ErrorCode.PAYMENT_NOT_FOUND)
            payment.applyNetCancelResult(pgTransactionRepository.getById(attempt.transaction.id), result, clock.instant())
        }
        // TODO: 결과를 모르는 망취소는 아직 자동 대사하지 않는다 (ADR-0005 남은 일)
        if (result !is PgResult.Success) log.error("망취소 실패, 수동 확인 필요 paymentId={} result={}", paymentId, result)
    }
}
