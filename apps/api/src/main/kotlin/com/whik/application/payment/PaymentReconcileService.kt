package com.whik.application.payment

import com.whik.domain.payment.CancelAttempt
import com.whik.domain.payment.CancelInquiryOutcome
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
 * 결과를 모르는 PG 요청을 다시 보내지 않고 PG 조회로 확정한다. 다시 보내면 이중 결제·이중 환불이 될 수 있다.
 *
 * - 승인: UNKNOWN, 멈춘 IN_PROGRESS(결과 반영 실패, 승인 중 서버 종료) → 원래 요청의 주문 번호·키로 조회.
 *   조회 결과가 금액 불일치면 승인 응답 때와 같이 망취소한다.
 * - 취소: UNKNOWN, 멈춘 REQUESTED → PG의 남은 금액(또는 요청 키로 찾은 취소 거래)과 우리 잔액을 비교해 확정 ([Payment.applyCancelInquiryResult]).
 *
 * 이지페이는 어제·오늘 요청만 조회할 수 있어, 이틀 넘게 확정되지 않으면 수동 확인이 필요하다.
 * 같은 건을 서버 여러 대가 동시에 확정하면 Payment의 낙관적 락이 나중 커밋을 실패시킨다 (건별로 잡아 로그만 남긴다).
 */
@Service
class PaymentReconcileService(
    private val paymentRepository: PaymentRepository,
    private val pgTransactionRepository: PgTransactionRepository,
    private val rentalRepository: RentalRepository,
    private val gatewayResolver: PaymentGatewayResolver,
    private val netCancelSender: NetCancelSender,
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

    fun reconcileUnknownCancels(): Int {
        val transactionIds = tx.read { pgTransactionRepository.findCancelIdsToReconcile(clock.instant().minus(STUCK_AFTER), BATCH_SIZE) }
        transactionIds.forEach { transactionId ->
            runCatching { reconcileCancel(transactionId) }.onFailure { log.warn("취소 대사 실패 pgTransactionId={}", transactionId, it) }
        }
        return transactionIds.size
    }

    private fun reconcile(paymentId: Long) {
        val inquiry =
            tx.read {
                val payment = findPayment(paymentId)
                pgTransactionRepository.findLatest(paymentId, PgTransactionType.APPROVAL)?.let(payment::inquiryOf)
            } ?: return
        val result = gatewayResolver.resolve(inquiry.provider).inquire(inquiry.request)
        val netCancel: CancelAttempt? =
            tx.write {
                val payment = findPayment(paymentId)
                payment.applyInquiryResult(pgTransactionRepository.getById(inquiry.transactionId), result, clock.instant())
                val rental = rentalRepository.findById(payment.rentalId) ?: throw WhikException(ErrorCode.RENTAL_NOT_FOUND)
                RentalSettlement.reflect(payment, rental)
                payment.beginNetCancel(clock.instant())?.also { pgTransactionRepository.save(it.transaction) }
            }
        netCancel?.let { netCancelSender.send(paymentId, it) }
    }

    private fun reconcileCancel(transactionId: Long) {
        val inquiry =
            tx.read {
                val transaction = pgTransactionRepository.getById(transactionId)
                findPayment(transaction.paymentId).cancelInquiryOf(transaction)
            } ?: return
        val result = gatewayResolver.resolve(inquiry.provider).inquireCancel(inquiry.request)
        val outcome =
            tx.write {
                val transaction = pgTransactionRepository.getById(transactionId)
                val unsettled = pgTransactionRepository.findUnsettled(transaction.paymentId, PgTransactionType.CANCEL)
                findPayment(transaction.paymentId).applyCancelInquiryResult(transaction, result, inquiry, unsettled, clock.instant())
            }
        if (outcome == CancelInquiryOutcome.NEEDS_MANUAL_CHECK) {
            log.warn("결과 모름 취소가 {} 넘게 확정되지 않음, 수동 확인 필요 pgTransactionId={} result={}", Payment.MANUAL_CHECK_AFTER, transactionId, result)
        }
    }

    private fun findPayment(paymentId: Long): Payment = paymentRepository.findById(paymentId) ?: throw WhikException(ErrorCode.PAYMENT_NOT_FOUND)

    companion object {
        /** PG 응답 대기(30초)보다 넉넉히 지나도 IN_PROGRESS·REQUESTED면 멈춘 것으로 본다 (PG 호출 중 서버가 죽은 경우) */
        val STUCK_AFTER: Duration = Duration.ofMinutes(2)
        const val BATCH_SIZE = 100
    }
}
