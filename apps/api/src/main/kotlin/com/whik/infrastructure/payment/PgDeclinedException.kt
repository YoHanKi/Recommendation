package com.whik.infrastructure.payment

/**
 * PG가 업무적으로 거절했다 (4xx, 카드 거절 등). PG는 정상이므로 서킷 브레이커 실패로 세지 않는다.
 */
class PgDeclinedException(
    val code: String,
    override val message: String,
) : RuntimeException(message)
