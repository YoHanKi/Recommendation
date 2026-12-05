package com.whik.infrastructure.payment.easypay

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * MID와 시크릿 키는 저장소에 두지 않고 환경변수(WHIK_PG_EASYPAY_MALL_ID, WHIK_PG_EASYPAY_SECRET_KEY)로 주입한다.
 */
@ConfigurationProperties("whik.pg.easypay")
class EasyPayProperties(
    val baseUrl: String,
    val mallId: String = "",
    val secretKey: String = "",
    /** 이용자가 등록창에서 카드 인증을 마친 뒤 돌아올 주소 */
    val returnUrl: String = "",
) {
    override fun toString(): String = "EasyPayProperties(baseUrl=$baseUrl, mallId=$mallId, secretKey=****)"
}
