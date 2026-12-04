package com.whik.infrastructure.payment

import com.whik.TestcontainersConfiguration
import com.whik.domain.payment.InquiryRequest
import com.whik.domain.payment.PgResult
import com.whik.infrastructure.payment.easypay.EasyPayGateway
import com.whik.infrastructure.payment.toss.TossPaymentsGateway
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.testcontainers.junit.jupiter.Testcontainers
import java.time.Instant
import java.util.UUID

/**
 * 실제 PG 테스트 환경에 요청을 보낸다. 키 환경변수가 있을 때만 실행된다.
 * 없는 주문을 조회해서 "인증은 통과했고 PG가 업무 응답을 돌려준다"는 것만 확인한다 (돈이 움직이지 않는 요청).
 */
@Tag("pg-sandbox")
@SpringBootTest
@Import(TestcontainersConfiguration::class)
@Testcontainers(disabledWithoutDocker = true)
class PgSandboxTest {
    @Autowired
    lateinit var toss: TossPaymentsGateway

    @Autowired
    lateinit var easyPay: EasyPayGateway

    @Test
    @EnabledIfEnvironmentVariable(named = "WHIK_PG_TOSS_SECRET_KEY", matches = "test_.+")
    fun `토스페이먼츠 테스트 환경 - 없는 주문 조회는 인증을 통과하고 NOT_FOUND로 거절된다`() {
        val result = toss.inquire(InquiryRequest("whik-${UUID.randomUUID()}", UUID.randomUUID().toString(), Instant.now()))

        assertThat(result).isInstanceOf(PgResult.Declined::class.java)
        assertThat((result as PgResult.Declined).code).isNotEqualTo("UNAUTHORIZED_KEY")
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "WHIK_PG_EASYPAY_SECRET_KEY", matches = ".+")
    fun `이지페이 테스트 환경 - 없는 거래 조회는 업무 응답(resCd)으로 거절된다`() {
        val result = easyPay.inquire(InquiryRequest("whik-${UUID.randomUUID()}", UUID.randomUUID().toString(), Instant.now()))

        assertThat(result).isInstanceOf(PgResult.Declined::class.java)
    }
}
