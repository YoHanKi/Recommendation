package com.whik.infrastructure.payment

import com.whik.domain.payment.PgTransaction
import com.whik.domain.payment.PgTransactionType
import org.springframework.data.jpa.repository.JpaRepository

interface PgTransactionJpaRepository : JpaRepository<PgTransaction, Long> {
    fun findFirstByPaymentIdAndTypeOrderByIdDesc(
        paymentId: Long,
        type: PgTransactionType,
    ): PgTransaction?
}
