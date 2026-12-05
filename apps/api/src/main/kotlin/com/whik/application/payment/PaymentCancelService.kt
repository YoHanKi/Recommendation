package com.whik.application.payment

import com.whik.domain.payment.Payment
import com.whik.domain.payment.PaymentGatewayResolver
import com.whik.domain.payment.PaymentRepository
import com.whik.domain.payment.PgTransactionRepository
import com.whik.domain.payment.orThrow
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import com.whik.support.tx.TransactionRunner
import org.springframework.stereotype.Service
import java.time.Clock

/**
 * 결제 취소(전액·부분). [tx] 잔액 예약 + PgTransaction 저장 → [밖] PG 취소 → [tx] 결과 반영.
 * 결과를 먼저 기록한 뒤, 성공이 아니면 오류로 알린다.
 */
@Service
class PaymentCancelService(
    private val paymentRepository: PaymentRepository,
    private val pgTransactionRepository: PgTransactionRepository,
    private val gatewayResolver: PaymentGatewayResolver,
    private val tx: TransactionRunner,
    private val clock: Clock,
) {
    fun cancel(
        paymentId: Long,
        amount: Long?,
        reason: String,
    ): PaymentResult.Detail {
        val attempt =
            tx.write {
                findPayment(paymentId).beginCancel(amount, reason, clock.instant()).also { pgTransactionRepository.save(it.transaction) }
            }
        val result = gatewayResolver.resolve(attempt.provider).cancel(attempt.request)
        val canceled =
            tx.write {
                val payment = findPayment(paymentId)
                payment.applyCancelResult(pgTransactionRepository.getById(attempt.transaction.id), result, clock.instant())
                PaymentResult.Detail.from(payment)
            }
        result.orThrow()
        return canceled
    }

    private fun findPayment(paymentId: Long): Payment = paymentRepository.findById(paymentId) ?: throw WhikException(ErrorCode.PAYMENT_NOT_FOUND)
}
