package com.whik.infrastructure.payment

import com.whik.domain.payment.PgTransaction
import com.whik.domain.payment.PgTransactionRepository
import com.whik.domain.payment.PgTransactionType
import org.springframework.stereotype.Repository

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
}
