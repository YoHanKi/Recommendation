package com.whik.application.payment

import com.whik.domain.payment.PgProvider
import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * @property defaultPg 새 카드를 등록할 PG
 */
@ConfigurationProperties("whik.payment")
class PaymentProperties(
    val defaultPg: PgProvider = PgProvider.TOSS_PAYMENTS,
)
