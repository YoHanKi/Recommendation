package com.whik.infrastructure.payment.toss

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 시크릿 키는 저장소에 두지 않고 환경변수(WHIK_PG_TOSS_SECRET_KEY)로 주입한다.
 */
@ConfigurationProperties("whik.pg.toss")
class TossPaymentsProperties(
    val baseUrl: String,
    val secretKey: String = "",
) {
    override fun toString(): String = "TossPaymentsProperties(baseUrl=$baseUrl, secretKey=****)"
}
