package com.whik.application.payment

import com.whik.domain.payment.Payment
import com.whik.domain.payment.PaymentGatewayResolver
import com.whik.domain.payment.PaymentRepository
import com.whik.domain.payment.PgTransactionRepository
import com.whik.domain.payment.PgTransactionType
import com.whik.domain.payment.RentalSettlement
import com.whik.domain.rental.RentalRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import com.whik.support.tx.TransactionRunner
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

/**
 * 결과를 모르는 승인(UNKNOWN, 멈춘 IN_PROGRESS)을 다시 보내지 않고 PG 조회로 확정한다. 다시 보내면 이중 결제가 될 수 있다.
 *
 * TODO: 조회 결과가 금액 불일치면 지금은 FAILED로만 두고 망취소하지 않는다 (로그로 수동 확인)
 * 이지페이는 어제·오늘 요청만 조회할 수 있어, 이틀 넘게 UNKNOWN이면 수동 확인이 필요하다.
 */
@Service
class PaymentReconcileService(
    private val paymentRepository: PaymentRepository,
    private val pgTransactionRepository: PgTransactionRepository,
    private val rentalRepository: RentalRepository,
    private val gatewayResolver: PaymentGatewayResolver,
    private val tx: TransactionRunner,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun reconcileUnknown(): Int {
        val paymentIds = tx.read { paymentRepository.findIdsToReconcile(clock.instant().minus(STUCK_AFTER), BATCH_SIZE) }
        paymentIds.forEach { paymentId ->
            runCatching { reconcile(paymentId) }.onFailure { log.warn("결제 대사 실패 paymentId={}", paymentId, it) }
        }
        return paymentIds.size
    }

    private fun reconcile(paymentId: Long) {
        val inquiry =
            tx.read {
                val payment = findPayment(paymentId)
                pgTransactionRepository.findLatest(paymentId, PgTransactionType.APPROVAL)?.let(payment::inquiryOf)
            } ?: return
        val result = gatewayResolver.resolve(inquiry.provider).inquire(inquiry.request)
        tx.write {
            val payment = findPayment(paymentId)
            payment.applyInquiryResult(pgTransactionRepository.getById(inquiry.transactionId), result, clock.instant())
            val rental = rentalRepository.findById(payment.rentalId) ?: throw WhikException(ErrorCode.RENTAL_NOT_FOUND)
            RentalSettlement.reflect(payment, rental)
        }
    }

    private fun findPayment(paymentId: Long): Payment = paymentRepository.findById(paymentId) ?: throw WhikException(ErrorCode.PAYMENT_NOT_FOUND)

    companion object {
        /** PG 응답 대기(30초)보다 넉넉히 지나도 IN_PROGRESS면 멈춘 것으로 본다 (승인 중 서버가 죽은 경우) */
        val STUCK_AFTER: Duration = Duration.ofMinutes(2)
        const val BATCH_SIZE = 100
    }
}
