package com.whik.domain.payment

import java.time.Instant

interface PgTransactionRepository {
    fun save(transaction: PgTransaction): PgTransaction

    fun getById(id: Long): PgTransaction

    fun findLatest(
        paymentId: Long,
        type: PgTransactionType,
    ): PgTransaction?

    /** [paymentId]의 [type] 요청 중 결과가 확정되지 않은 것 (REQUESTED, UNKNOWN) */
    fun findUnsettled(
        paymentId: Long,
        type: PgTransactionType,
    ): List<PgTransaction>

    /** 결과를 모르는 취소 요청: UNKNOWN, 또는 [requestedBefore] 전에 기록하고 REQUESTED로 멈춘 요청 (보내는 중 서버가 죽은 경우) */
    fun findCancelIdsToReconcile(
        requestedBefore: Instant,
        limit: Int,
    ): List<Long>
}
