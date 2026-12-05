package com.whik.support.tx

import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate

/**
 * 한 유스케이스 안에서 트랜잭션을 구간별로 나눌 때 쓴다.
 *
 * 외부 시스템(PG 등) 호출은 DB 트랜잭션 밖에서 해야 한다. 메서드에 `@Transactional`을 붙이면
 * 외부 호출까지 한 트랜잭션에 들어가므로, "저장 → 외부 호출 → 결과 저장"을 이걸로 나눈다.
 * 외부 호출이 없는 유스케이스는 평소처럼 `@Transactional`을 쓴다.
 */
@Component
class TransactionRunner(
    transactionManager: PlatformTransactionManager,
) {
    private val writeTemplate = TransactionTemplate(transactionManager)
    private val readTemplate = TransactionTemplate(transactionManager).apply { isReadOnly = true }

    fun <T> write(block: () -> T): T = run(writeTemplate, block)

    fun <T> read(block: () -> T): T = run(readTemplate, block)

    @Suppress("UNCHECKED_CAST")
    private fun <T> run(
        template: TransactionTemplate,
        block: () -> T,
    ): T = template.execute { block() } as T
}
