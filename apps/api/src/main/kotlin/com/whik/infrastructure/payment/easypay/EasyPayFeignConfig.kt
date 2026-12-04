package com.whik.infrastructure.payment.easypay

import com.whik.infrastructure.payment.PgDeclinedException
import com.whik.infrastructure.payment.PgServerException
import feign.codec.ErrorDecoder
import org.springframework.context.annotation.Bean

/**
 * EasyPayClient 전용 설정. @Configuration을 붙이지 않는다 (붙이면 모든 Feign 클라이언트에 적용된다).
 * 이지페이는 업무 실패를 HTTP 200 + resCd로 돌려주므로, 여기서는 HTTP 오류만 다룬다.
 */
class EasyPayFeignConfig {
    @Bean
    fun easyPayErrorDecoder(): ErrorDecoder =
        ErrorDecoder { _, response ->
            if (response.status() >= 500) {
                PgServerException(response.status(), null, "이지페이 서버 오류")
            } else {
                PgDeclinedException("HTTP_${response.status()}", "이지페이 요청 오류")
            }
        }
}
