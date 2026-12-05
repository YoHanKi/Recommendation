package com.whik.application.payment

import com.whik.domain.payment.Approval
import com.whik.domain.payment.ApprovalAttempt
import com.whik.domain.payment.CancelAttempt
import com.whik.domain.payment.CancelRequest
import com.whik.domain.payment.Payment
import com.whik.domain.payment.PaymentGatewayResolver
import com.whik.domain.payment.PaymentMethodRepository
import com.whik.domain.payment.PaymentRepository
import com.whik.domain.payment.PgResult
import com.whik.domain.payment.PgTransactionRepository
import com.whik.domain.payment.RentalSettlement
import com.whik.domain.payment.orThrow
import com.whik.domain.rental.RentalRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import com.whik.support.tx.TransactionRunner
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.util.UUID

/**
 * 대여 요금 승인 (반납 후 결제, 미납 재결제, 누락 결제).
 *
 * 승인 한 번 = [tx] 준비(Payment IN_PROGRESS + PgTransaction 먼저 저장) → [밖] PG 승인 → [tx] 결과 반영.
 * 결과 판단은 Payment 엔티티가, 대여 상태 동기화는 RentalSettlement가 한다.
 */
@Service
class PaymentService(
    private val rentalRepository: RentalRepository,
    private val paymentRepository: PaymentRepository,
    private val pgTransactionRepository: PgTransactionRepository,
    private val paymentMethodRepository: PaymentMethodRepository,
    private val gatewayResolver: PaymentGatewayResolver,
    private val tx: TransactionRunner,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** 반납한 대여를 결제한다. 이미 시작된 결제면 아무것도 하지 않는다 (이벤트와 누락 스캔이 겹쳐도 한 번만 승인). */
    fun payForRental(rentalId: Long) {
        val paymentId =
            tx.write {
                val rental = rentalRepository.findById(rentalId) ?: throw WhikException(ErrorCode.RENTAL_NOT_FOUND)
                val payment =
                    paymentRepository.findByRentalId(rentalId)
                        ?: paymentRepository.save(Payment.create(rental.id, rental.memberId, rental.payableAmount(), clock.instant()))
                RentalSettlement.reflect(payment, rental)
                payment.id
            }
        approve(paymentId)
    }

    /** 미납 재결제. 지금 등록된 카드로 새 주문 번호를 써서 다시 승인한다. 거절되면 오류로 알린다. */
    fun retry(
        memberId: Long,
        paymentId: Long,
    ): PaymentResult.Detail {
        tx.write { findPayment(paymentId).apply { ensureOwnedBy(memberId) }.reopenForRetry() }
        val result = approve(paymentId) ?: throw WhikException(ErrorCode.PAYMENT_METHOD_REQUIRED)
        result.orThrow()
        return tx.read { PaymentResult.Detail.from(findPayment(paymentId)) }
    }

    /** 반납 후 [MISSED_GRACE]가 지나도 결제가 시작되지 않은 대여를 결제한다 (커밋 직후 서버가 죽어 이벤트가 사라진 경우). */
    fun payMissedRentals(): Int {
        val rentalIds = tx.read { paymentRepository.findRentalIdsAwaitingPayment(clock.instant().minus(MISSED_GRACE), BATCH_SIZE) }
        rentalIds.forEach { rentalId ->
            runCatching { payForRental(rentalId) }.onFailure { log.warn("누락 결제 처리 실패 rentalId={}", rentalId, it) }
        }
        return rentalIds.size
    }

    /** 시작할 결제가 없으면 null */
    private fun approve(paymentId: Long): PgResult<Approval>? {
        val attempt = tx.write { prepareApproval(paymentId) } ?: return null
        val result = gatewayResolver.resolve(attempt.provider).approve(attempt.request)
        recordApproval(paymentId, attempt, result)?.let { netCancel(paymentId, it) }
        return result
    }

    private fun prepareApproval(paymentId: Long): ApprovalAttempt? {
        val payment = findPayment(paymentId)
        val attempt = payment.beginApproval(paymentMethodRepository.findLatestActive(payment.memberId), clock.instant())
        attempt?.let { pgTransactionRepository.save(it.transaction) }
        settle(payment)
        return attempt
    }

    /** 결과를 반영하고, 금액 불일치면 망취소할 요청을 돌려준다. 승인됐는데 반영이 실패하면 PG 승인만 남으므로 바로 망취소한다. */
    private fun recordApproval(
        paymentId: Long,
        attempt: ApprovalAttempt,
        result: PgResult<Approval>,
    ): CancelAttempt? =
        try {
            tx.write {
                val payment = findPayment(paymentId)
                payment.applyApprovalResult(pgTransactionRepository.getById(attempt.transaction.id), result, clock.instant())
                settle(payment)
                payment.beginNetCancel(clock.instant())?.also { pgTransactionRepository.save(it.transaction) }
            }
        } catch (e: RuntimeException) {
            if (result is PgResult.Success) emergencyCancel(attempt, result.value)
            throw e
        }

    private fun netCancel(
        paymentId: Long,
        attempt: CancelAttempt,
    ) {
        val result = gatewayResolver.resolve(attempt.provider).cancel(attempt.request)
        tx.write { findPayment(paymentId).applyNetCancelResult(pgTransactionRepository.getById(attempt.transaction.id), result, clock.instant()) }
        if (result !is PgResult.Success) log.error("망취소 실패, 수동 확인 필요 paymentId={} result={}", paymentId, result)
    }

    private fun emergencyCancel(
        attempt: ApprovalAttempt,
        approval: Approval,
    ) {
        val request = CancelRequest(approval.pgPaymentKey, null, "결과 반영 실패 망취소", UUID.randomUUID().toString().replace("-", ""), clock.instant())
        val result = gatewayResolver.resolve(attempt.provider).cancel(request)
        log.error("승인 결과를 저장하지 못해 망취소 orderId={} result={}", attempt.request.orderId, result)
    }

    private fun settle(payment: Payment) {
        val rental = rentalRepository.findById(payment.rentalId) ?: throw WhikException(ErrorCode.RENTAL_NOT_FOUND)
        RentalSettlement.reflect(payment, rental)
    }

    private fun findPayment(paymentId: Long): Payment = paymentRepository.findById(paymentId) ?: throw WhikException(ErrorCode.PAYMENT_NOT_FOUND)

    companion object {
        /** 이벤트로 처리될 시간을 주고 나서 누락으로 본다 */
        val MISSED_GRACE: Duration = Duration.ofMinutes(1)
        const val BATCH_SIZE = 100
    }
}
