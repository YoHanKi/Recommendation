package com.whik.domain.payment

/** 카드를 등록한 PG의 게이트웨이를 고른다. 빌링키는 발급한 PG에서만 쓸 수 있다. */
interface PaymentGatewayResolver {
    fun resolve(provider: PgProvider): PaymentGateway
}
