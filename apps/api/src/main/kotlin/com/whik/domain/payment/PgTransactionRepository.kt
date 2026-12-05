package com.whik.domain.payment

interface PgTransactionRepository {
    fun save(transaction: PgTransaction): PgTransaction

    fun getById(id: Long): PgTransaction

    fun findLatest(
        paymentId: Long,
        type: PgTransactionType,
    ): PgTransaction?
}
