package com.whik.infrastructure.payment

import com.whik.domain.payment.PgTransaction
import com.whik.domain.payment.PgTransactionRepository
import com.whik.domain.payment.PgTransactionStatus
import com.whik.domain.payment.PgTransactionType
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class PgTransactionRepositoryAdapter(
    private val jpa: PgTransactionJpaRepository,
) : PgTransactionRepository {
    override fun save(transaction: PgTransaction): PgTransaction = jpa.save(transaction)

    override fun getById(id: Long): PgTransaction = jpa.findById(id).orElseThrow { IllegalStateException("PG 요청 기록이 없다: $id") }

    override fun findLatest(
        paymentId: Long,
        type: PgTransactionType,
    ): PgTransaction? = jpa.findFirstByPaymentIdAndTypeOrderByIdDesc(paymentId, type)

    override fun findUnsettled(
        paymentId: Long,
        type: PgTransactionType,
    ): List<PgTransaction> = jpa.findByPaymentIdAndTypeAndStatusIn(paymentId, type, UNSETTLED)

    override fun findCancelIdsToReconcile(
        requestedBefore: Instant,
        limit: Int,
    ): List<Long> =
        jpa.findIdsToReconcile(
            PgTransactionType.CANCEL,
            PgTransactionStatus.UNKNOWN,
            PgTransactionStatus.REQUESTED,
            requestedBefore,
            PageRequest.of(0, limit),
        )

    companion object {
        private val UNSETTLED = listOf(PgTransactionStatus.REQUESTED, PgTransactionStatus.UNKNOWN)
    }
}
