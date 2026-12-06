package com.whik.domain.payment

import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.Version
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * 대여 한 건의 결제. 금액이 걸린 상태 변경(승인, 실패, 취소)은 모두 이 클래스의 메서드로만 한다.
 *
 * PG 호출은 하지 않는다. "보낼 준비"(begin…)로 요청과 PgTransaction을 만들어 돌려주고,
 * 서비스가 트랜잭션 밖에서 보낸 뒤 결과를 apply…로 되돌려 준다.
 */
@Entity
@Table(name = "payments")
class Payment private constructor(
    rentalId: Long,
    memberId: Long,
    amount: Long,
    createdAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    /** 현재 승인 시도의 주문 번호. 재결제 때 새로 발급한다 */
    @Column(nullable = false, unique = true)
    var orderId: String = newKey()
        protected set

    @Column(nullable = false, unique = true, updatable = false)
    var rentalId: Long = rentalId
        protected set

    @Column(nullable = false, updatable = false)
    var memberId: Long = memberId
        protected set

    var paymentMethodId: Long? = null
        protected set

    @Enumerated(EnumType.STRING)
    var pgProvider: PgProvider? = null
        protected set

    @Column(nullable = false, updatable = false)
    var amount: Long = amount
        protected set

    /** 취소하고 남은 금액. 취소 요청을 보내기 전에 먼저 줄여(예약) 동시 취소로 잔액을 넘지 않게 한다 */
    @Column(nullable = false)
    var balanceAmount: Long = 0L
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: PaymentStatus = PaymentStatus.READY
        protected set

    var pgPaymentKey: String? = null
        protected set

    var approvedAt: Instant? = null
        protected set

    var attemptedAt: Instant? = null
        protected set

    var failureCode: String? = null
        protected set

    var failureMessage: String? = null
        protected set

    @Column(nullable = false, updatable = false)
    var createdAt: Instant = createdAt
        protected set

    /** 낙관적 락. 같은 결제를 두 곳에서 동시에 시작·취소하면 나중 커밋이 실패한다 */
    @Version
    var version: Long = 0L
        protected set

    fun ensureOwnedBy(memberId: Long) {
        if (this.memberId != memberId) throw WhikException(ErrorCode.PAYMENT_NOT_FOUND)
    }

    // ---------- 승인 ----------

    /**
     * 승인 요청을 준비한다. READY가 아니면 null (이미 진행 중이거나 끝났다: 이벤트와 누락 스캔이 겹쳐도 한 번만 시작한다).
     * 쓸 카드가 없으면 FAILED로 끝내고 null.
     */
    fun beginApproval(
        method: PaymentMethod?,
        at: Instant,
    ): ApprovalAttempt? {
        if (status != PaymentStatus.READY) return null
        if (method == null || !method.isActive()) {
            fail(NO_PAYMENT_METHOD, "결제할 카드가 없다")
            return null
        }
        paymentMethodId = method.id
        pgProvider = method.pgProvider
        status = PaymentStatus.IN_PROGRESS
        attemptedAt = at
        val key = newKey()
        return ApprovalAttempt(
            provider = method.pgProvider,
            transaction = PgTransaction.of(id, PgTransactionType.APPROVAL, orderId, key, amount, at),
            request = method.approvalRequest(orderId, ORDER_NAME, amount, key, at),
        )
    }

    /** 승인 결과를 반영한다. 승인됐는데 금액이 다르면 받아들이지 않고 FAILED로 둔다 (망취소는 [beginNetCancel]). */
    fun applyApprovalResult(
        transaction: PgTransaction,
        result: PgResult<Approval>,
        at: Instant,
    ) {
        check(status == PaymentStatus.IN_PROGRESS || status == PaymentStatus.UNKNOWN) { "승인 결과를 받을 상태가 아니다: $status" }
        transaction.record(result, at, (result as? PgResult.Success)?.value?.pgPaymentKey)
        when (result) {
            is PgResult.Success -> accept(result.value, at)
            is PgResult.Declined -> fail(result.code, result.message)
            is PgResult.Unknown -> status = PaymentStatus.UNKNOWN
            is PgResult.NotSent -> status = PaymentStatus.READY
        }
    }

    private fun accept(
        approval: Approval,
        at: Instant,
    ) {
        pgPaymentKey = approval.pgPaymentKey
        if (approval.approvedAmount != amount) {
            fail(AMOUNT_MISMATCH, "요청 $amount 원, 승인 ${approval.approvedAmount} 원")
            return
        }
        status = PaymentStatus.APPROVED
        balanceAmount = amount
        approvedAt = at
    }

    // ---------- 결과 모름 대사 ----------

    /** 결과를 모르는 승인을 원래 요청의 주문 번호·멱등 키·요청 시각으로 조회할 준비. 대상이 아니면 null */
    fun inquiryOf(transaction: PgTransaction): InquiryAttempt? {
        if (status != PaymentStatus.UNKNOWN && status != PaymentStatus.IN_PROGRESS) return null
        val provider = pgProvider ?: return null
        return InquiryAttempt(provider, transaction.id, InquiryRequest(transaction.orderId, transaction.idempotencyKey, transaction.requestedAt))
    }

    /** 조회 결과: 승인돼 있으면 승인, PG에 승인이 없으면 실패. 조회도 실패하면 UNKNOWN으로 두고 다음에 다시 조회한다. */
    fun applyInquiryResult(
        transaction: PgTransaction,
        result: PgResult<Approval>,
        at: Instant,
    ) {
        when (result) {
            is PgResult.Success, is PgResult.Declined -> applyApprovalResult(transaction, result, at)
            is PgResult.Unknown, is PgResult.NotSent -> status = PaymentStatus.UNKNOWN
        }
    }

    // ---------- 망취소 ----------

    /** 승인됐지만 금액이 달라 받아들이지 않은 결제를 PG에서 취소할 준비. 해당이 없으면 null */
    fun beginNetCancel(at: Instant): CancelAttempt? {
        val key = pgPaymentKey
        val provider = pgProvider
        if (status != PaymentStatus.FAILED || failureCode != AMOUNT_MISMATCH || key == null || provider == null) return null
        val idempotencyKey = newKey()
        return CancelAttempt(
            provider = provider,
            transaction = PgTransaction.of(id, PgTransactionType.NET_CANCEL, orderId, idempotencyKey, amount, at),
            request = CancelRequest(key, null, "승인 금액 불일치 망취소", idempotencyKey, at),
        )
    }

    fun applyNetCancelResult(
        transaction: PgTransaction,
        result: PgResult<Cancellation>,
        at: Instant,
    ) {
        transaction.record(result, at)
        if (result is PgResult.Success) failureCode = AMOUNT_MISMATCH_CANCELED
    }

    // ---------- 재결제 ----------

    /** 실패한 결제를 다시 시도할 수 있게 연다. 거절된 주문 번호를 재사용하지 않도록 새로 발급한다. */
    fun reopenForRetry() {
        if (status != PaymentStatus.FAILED) throw WhikException(ErrorCode.PAYMENT_NOT_RETRYABLE)
        status = PaymentStatus.READY
        orderId = newKey()
        pgPaymentKey = null
        failureCode = null
        failureMessage = null
    }

    // ---------- 취소 ----------

    /** 취소 준비. 잔액을 먼저 줄여 예약한다. [amount]가 null이면 남은 금액 전부 */
    fun beginCancel(
        amount: Long?,
        reason: String,
        at: Instant,
    ): CancelAttempt {
        if (status != PaymentStatus.APPROVED && status != PaymentStatus.PARTIAL_CANCELED) throw WhikException(ErrorCode.PAYMENT_NOT_CANCELABLE)
        val cancelAmount = amount ?: balanceAmount
        if (cancelAmount <= 0 || cancelAmount > balanceAmount) throw WhikException(ErrorCode.CANCEL_AMOUNT_EXCEEDED)
        val isFullCancel = cancelAmount == this.amount
        balanceAmount -= cancelAmount
        val key = newKey()
        return CancelAttempt(
            provider = checkNotNull(pgProvider),
            transaction = PgTransaction.of(id, PgTransactionType.CANCEL, orderId, key, cancelAmount, at),
            request = CancelRequest(checkNotNull(pgPaymentKey), if (isFullCancel) null else cancelAmount, reason, key, at),
        )
    }

    /**
     * 취소 결과: 성공이면 상태 확정, 거절·미전송이면 예약한 잔액을 되돌린다.
     * 결과를 모르면 예약을 유지한다. 되돌렸는데 PG에서는 취소됐다면 다음 취소가 같은 돈을 또 환불할 수 있어서다.
     * 대사 배치가 PG 조회로 확정한다 ([applyCancelInquiryResult]).
     */
    fun applyCancelResult(
        transaction: PgTransaction,
        result: PgResult<Cancellation>,
        at: Instant,
    ) {
        transaction.record(result, at)
        when (result) {
            is PgResult.Success -> status = if (balanceAmount == 0L) PaymentStatus.CANCELED else PaymentStatus.PARTIAL_CANCELED
            is PgResult.Declined, is PgResult.NotSent -> restoreReservation(transaction.amount)
            is PgResult.Unknown -> Unit
        }
    }

    /**
     * 취소되지 않은 예약을 되돌린다. 이 예약이 걸린 동안 다른 취소가 성공해 잔액 0으로 CANCELED가 됐다면,
     * 되돌린 금액이 남으므로 PARTIAL_CANCELED로 고친다.
     */
    private fun restoreReservation(reserved: Long) {
        balanceAmount += reserved
        if (status == PaymentStatus.CANCELED) status = PaymentStatus.PARTIAL_CANCELED
    }

    // ---------- 결과 모름 취소 대사 ----------

    /**
     * 결과를 모르는 취소(UNKNOWN, 멈춘 REQUESTED)를 조회할 준비. 지금 잔액을 함께 담는다.
     * 결과가 이미 확정됐거나 취소 요청이 아니면 null.
     */
    fun cancelInquiryOf(transaction: PgTransaction): CancelInquiryAttempt? {
        if (transaction.paymentId != id || transaction.type != PgTransactionType.CANCEL || !transaction.isUnsettled()) return null
        val key = pgPaymentKey ?: return null
        val provider = pgProvider ?: return null
        return CancelInquiryAttempt(provider, transaction.id, balanceAmount, CancelInquiryRequest(key, transaction.idempotencyKey, transaction.requestedAt))
    }

    /**
     * 조회 결과로 결과 모름 취소를 확정한다. 취소를 다시 보내지 않는다. 판단이 서지 않으면 아무것도 바꾸지 않는다.
     *
     * | PG 조회 결과 | 판단 |
     * |---|---|
     * | 이 취소를 요청 키로 찾았고 금액이 같다 | 반영됨 → 취소 성공 확정 |
     * | PG 남은 금액 == 우리 잔액 (이 취소의 예약이 이미 빠진 값) | 반영됨 → 취소 성공 확정 |
     * | PG 남은 금액 == 우리 잔액 + 이 취소 금액 | 반영 안 됨 → 예약을 되돌린다 |
     * | 그 밖의 금액, 결과 모르는 다른 취소가 있음, 조회 뒤 우리 잔액이 바뀜, 조회 실패 | 그대로 둔다 (다음 대사 때 다시) |
     *
     * 결과 모르는 취소가 둘 이상이면 PG 남은 금액이 어느 취소를 반영한 것인지 가릴 수 없다.
     * 조회하는 사이 새 취소가 시작·확정되면 PG 남은 금액이 어느 시점 값인지 알 수 없다 (그래서 [CancelInquiryAttempt.balanceAtInquiry]와 비교한다).
     *
     * @param unsettledCancels 이 결제의 결과가 확정되지 않은 취소 요청 전부 ([transaction] 포함)
     */
    fun applyCancelInquiryResult(
        transaction: PgTransaction,
        result: PgResult<CancelCheck>,
        inquiry: CancelInquiryAttempt,
        unsettledCancels: List<PgTransaction>,
        at: Instant,
    ): CancelInquiryOutcome {
        if (!transaction.isUnsettled()) return CancelInquiryOutcome.ALREADY_SETTLED
        val comparable = unsettledCancels.none { it.idempotencyKey != transaction.idempotencyKey } && balanceAmount == inquiry.balanceAtInquiry
        val reflected = if (comparable && result is PgResult.Success) isReflected(result.value, transaction.amount) else null
        return when (reflected) {
            true -> {
                applyCancelResult(transaction, PgResult.Success(Cancellation(transaction.amount, balanceAmount)), at)
                CancelInquiryOutcome.CONFIRMED
            }
            false -> {
                applyCancelResult(transaction, PgResult.Declined(CANCEL_NOT_REFLECTED, "대사 조회 결과 PG에 반영되지 않은 취소"), at)
                CancelInquiryOutcome.RESTORED
            }
            null ->
                if (transaction.requestedAt.plus(MANUAL_CHECK_AFTER) <= at) CancelInquiryOutcome.NEEDS_MANUAL_CHECK else CancelInquiryOutcome.UNRESOLVED
        }
    }

    /** true: PG에 반영됨, false: 반영 안 됨, null: 판단할 수 없음 */
    private fun isReflected(
        check: CancelCheck,
        cancelAmount: Long,
    ): Boolean? =
        when (check) {
            is CancelCheck.Applied -> if (check.canceledAmount == cancelAmount) true else null
            is CancelCheck.Remaining ->
                when (check.balanceAmount) {
                    balanceAmount -> true
                    balanceAmount + cancelAmount -> false
                    else -> null
                }
        }

    private fun fail(
        code: String,
        message: String,
    ) {
        status = PaymentStatus.FAILED
        failureCode = code.take(MAX_CODE)
        failureMessage = message.take(MAX_MESSAGE)
    }

    companion object {
        const val ORDER_NAME = "휙 대여 요금"
        const val NO_PAYMENT_METHOD = "NO_PAYMENT_METHOD"
        const val AMOUNT_MISMATCH = "AMOUNT_MISMATCH"
        const val AMOUNT_MISMATCH_CANCELED = "AMOUNT_MISMATCH_CANCELED"

        /** 결과 모름 취소를 대사 조회로 "반영 안 됨"이라 확정했을 때 PgTransaction에 남기는 코드 */
        const val CANCEL_NOT_REFLECTED = "CANCEL_NOT_REFLECTED"

        /** 결과 모름 취소가 이만큼 지나도 확정되지 않으면 수동 확인 대상이다 (이지페이는 어제·오늘 요청만 조회된다) */
        val MANUAL_CHECK_AFTER: Duration = Duration.ofDays(1)
        private const val MAX_CODE = 60
        private const val MAX_MESSAGE = 500

        /** 결제할 금액이 없으면(요금 0원) PG를 부르지 않고 바로 승인으로 둔다. */
        fun create(
            rentalId: Long,
            memberId: Long,
            amount: Long,
            at: Instant,
        ): Payment {
            require(amount >= 0) { "결제 금액이 음수다" }
            return Payment(rentalId, memberId, amount, at).apply {
                if (amount == 0L) {
                    status = PaymentStatus.APPROVED
                    approvedAt = at
                }
            }
        }

        /** PG 주문 번호·멱등 키 길이 제한을 넘지 않게 하이픈 없는 UUID(32자) */
        private fun newKey(): String = UUID.randomUUID().toString().replace("-", "")
    }
}
