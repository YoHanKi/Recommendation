package com.whik.infrastructure.payment

import com.whik.domain.payment.PaymentGateway
import com.whik.domain.payment.PaymentGatewayResolver
import com.whik.domain.payment.PgProvider
import org.springframework.stereotype.Component

@Component
class PaymentGatewayRouter(
    gateways: List<PaymentGateway>,
) : PaymentGatewayResolver {
    private val byProvider: Map<PgProvider, PaymentGateway> = gateways.associateBy { it.provider }

    override fun resolve(provider: PgProvider): PaymentGateway =
        byProvider[provider] ?: throw IllegalStateException("등록되지 않은 PG: $provider")
}
