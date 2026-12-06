package com.whik.domain.payment

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/**
 * PG에 보낸 요청 한 번. **보내기 전에 먼저 저장**하고 결과를 받아 채운다.
 * 응답이 없을 때 무엇을 보냈는지(주문 번호, 멱등 키, 요청 시각)로 조회하고, 분쟁 때 요청·응답 이력을 그대로 보여 준다.
 */
@Entity
@Table(name = "pg_transactions")
class PgTransaction private constructor(
    paymentId: Long,
    type: PgTransactionType,
    orderId: String,
    idempotencyKey: String,
    amount: Long,
    requestedAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, updatable = false)
    var paymentId: Long = paymentId
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    var type: PgTransactionType = type
        protected set

    @Column(nullable = false, updatable = false)
    var orderId: String = orderId
        protected set

    @Column(nullable = false, unique = true, updatable = false)
    var idempotencyKey: String = idempotencyKey
        protected set

    @Column(nullable = false, updatable = false)
    var amount: Long = amount
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: PgTransactionStatus = PgTransactionStatus.REQUESTED
        protected set

    var pgTransactionKey: String? = null
        protected set

    var resultCode: String? = null
        protected set

    var resultMessage: String? = null
        protected set

    @Column(nullable = false, updatable = false)
    var requestedAt: Instant = requestedAt
        protected set

    var respondedAt: Instant? = null
        protected set

    /** 결과가 확정되지 않았다: 보냈는지조차 모르거나(REQUESTED) 보냈는데 결과를 모른다(UNKNOWN) */
    fun isUnsettled(): Boolean = status == PgTransactionStatus.REQUESTED || status == PgTransactionStatus.UNKNOWN

    fun record(
        result: PgResult<*>,
        at: Instant,
        pgTransactionKey: String? = null,
    ) {
        status =
            when (result) {
                is PgResult.Success -> PgTransactionStatus.SUCCEEDED
                is PgResult.Declined -> PgTransactionStatus.DECLINED
                is PgResult.Unknown -> PgTransactionStatus.UNKNOWN
                is PgResult.NotSent -> PgTransactionStatus.NOT_SENT
            }
        when (result) {
            is PgResult.Success -> this.pgTransactionKey = pgTransactionKey
            is PgResult.Declined -> resultOf(result.code, result.message)
            is PgResult.Unknown -> resultOf(null, result.reason)
            is PgResult.NotSent -> resultOf(null, result.reason)
        }
        respondedAt = at
    }

    private fun resultOf(
        code: String?,
        message: String,
    ) {
        resultCode = code?.take(MAX_CODE)
        resultMessage = message.take(MAX_MESSAGE)
    }

    companion object {
        private const val MAX_CODE = 60
        private const val MAX_MESSAGE = 500

        fun of(
            paymentId: Long,
            type: PgTransactionType,
            orderId: String,
            idempotencyKey: String,
            amount: Long,
            at: Instant,
        ): PgTransaction = PgTransaction(paymentId, type, orderId, idempotencyKey, amount, at)
    }
}
