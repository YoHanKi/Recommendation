package com.whik.infrastructure.payment.toss

import com.whik.infrastructure.payment.PgDeclinedException
import com.whik.infrastructure.payment.PgServerException
import feign.RequestInterceptor
import feign.codec.ErrorDecoder
import org.springframework.context.annotation.Bean
import tools.jackson.databind.ObjectMapper
import java.util.Base64

/**
 * TossPaymentsClient 전용 설정. @Configuration을 붙이지 않는다:
 * 붙이면 컴포넌트 스캔에 걸려 모든 Feign 클라이언트에 적용된다.
 */
class TossPaymentsFeignConfig {
    /** 시크릿 키 뒤에 ':'을 붙여 Base64로 인코딩한 Basic 인증 */
    @Bean
    fun tossAuthorizationInterceptor(properties: TossPaymentsProperties): RequestInterceptor {
        val token = Base64.getEncoder().encodeToString("${properties.secretKey}:".toByteArray(Charsets.UTF_8))
        return RequestInterceptor { it.header("Authorization", "Basic $token") }
    }

    /** 4xx는 업무 거절, 5xx·409(멱등 요청 처리 중)는 결과를 알 수 없는 오류로 바꾼다. */
    @Bean
    fun tossErrorDecoder(objectMapper: ObjectMapper): ErrorDecoder =
        ErrorDecoder { _, response ->
            val error =
                runCatching {
                    response.body()?.asInputStream()?.use { objectMapper.readValue(it, TossErrorResponse::class.java) }
                }.getOrNull()
            val code = error?.code ?: "HTTP_${response.status()}"
            val message = error?.message ?: "토스페이먼츠 오류 응답"
            when {
                response.status() >= 500 || response.status() == 409 -> PgServerException(response.status(), code, message)
                else -> PgDeclinedException(code, message)
            }
        }
}
