package com.whik.infrastructure.payment

import com.whik.domain.payment.PgTransaction
import com.whik.domain.payment.PgTransactionStatus
import com.whik.domain.payment.PgTransactionType
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface PgTransactionJpaRepository : JpaRepository<PgTransaction, Long> {
    fun findFirstByPaymentIdAndTypeOrderByIdDesc(
        paymentId: Long,
        type: PgTransactionType,
    ): PgTransaction?

    fun findByPaymentIdAndTypeAndStatusIn(
        paymentId: Long,
        type: PgTransactionType,
        statuses: Collection<PgTransactionStatus>,
    ): List<PgTransaction>

    @Query(
        """
        select t.id from PgTransaction t
        where t.type = :type and (t.status = :unknown or (t.status = :requested and t.requestedAt < :requestedBefore))
        order by t.id
        """,
    )
    fun findIdsToReconcile(
        type: PgTransactionType,
        unknown: PgTransactionStatus,
        requested: PgTransactionStatus,
        requestedBefore: Instant,
        pageable: Pageable,
    ): List<Long>
}
