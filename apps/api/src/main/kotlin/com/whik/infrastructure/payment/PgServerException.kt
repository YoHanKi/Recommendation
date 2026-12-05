package com.whik.infrastructure.payment

/**
 * PG 쪽 오류 (5xx). 처리됐는지 알 수 없고, 반복되면 서킷을 연다.
 */
class PgServerException(
    val status: Int,
    val code: String?,
    override val message: String,
) : RuntimeException(message)
