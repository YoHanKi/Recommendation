package com.whik.infrastructure.payment

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.equalToJson
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.okJson
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.whik.domain.payment.Approval
import com.whik.domain.payment.ApprovalRequest
import com.whik.domain.payment.BillingKey
import com.whik.domain.payment.CancelCheck
import com.whik.domain.payment.CancelInquiryRequest
import com.whik.domain.payment.InquiryRequest
import com.whik.domain.payment.PgResult
import com.whik.infrastructure.payment.toss.TossPaymentsGateway
import io.github.resilience4j.circuitbreaker.CircuitBreaker
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Instant
import java.util.Base64

class TossPaymentsGatewayTest : PgWireMockTestSupport() {
    @Autowired
    lateinit var gateway: TossPaymentsGateway

    private val approvePath = "/v1/billing/bk_test_123"

    @Test
    fun `승인 성공 - Basic 인증과 멱등 키를 보내고 승인 결과를 돌려준다`() {
        wireMock.stubFor(
            post(urlPathEqualTo(approvePath)).willReturn(
                okJson("""{"paymentKey":"pk_1","orderId":"order-1","status":"DONE","totalAmount":2500,"balanceAmount":2500}"""),
            ),
        )

        val result = gateway.approve(approvalRequest())

        assertThat(result).isEqualTo(PgResult.Success(Approval("pk_1", 2500)))
        val basic = Base64.getEncoder().encodeToString("test_sk_dummy:".toByteArray())
        wireMock.verify(
            postRequestedFor(urlPathEqualTo(approvePath))
                .withHeader("Authorization", equalTo("Basic $basic"))
                .withHeader("Idempotency-Key", equalTo("idem-1"))
                .withRequestBody(
                    equalToJson("""{"customerKey":"ck-1","amount":2500,"orderId":"order-1","orderName":"휙 대여 요금"}"""),
                ),
        )
    }

    @Test
    fun `카드 거절은 Declined이고 서킷 실패로 세지 않는다`() {
        wireMock.stubFor(
            post(urlPathEqualTo(approvePath)).willReturn(
                aResponse().withStatus(403).withHeader("Content-Type", "application/json")
                    .withBody("""{"code":"REJECT_CARD_PAYMENT","message":"한도초과 혹은 잔액부족으로 결제에 실패했습니다."}"""),
            ),
        )

        val results = (1..6).map { gateway.approve(approvalRequest()) }

        assertThat(results).allMatch { it is PgResult.Declined && it.code == "REJECT_CARD_PAYMENT" }
        assertThat(circuitBreaker().state).isEqualTo(CircuitBreaker.State.CLOSED)
    }

    @Test
    fun `응답 시간 초과는 Unknown이다 - 승인됐을 수 있으므로 다시 보내지 않고 조회한다`() {
        wireMock.stubFor(
            post(urlPathEqualTo(approvePath)).willReturn(
                okJson("""{"paymentKey":"pk_1","orderId":"order-1","status":"DONE","totalAmount":2500}""").withFixedDelay(1500),
            ),
        )

        val result = gateway.approve(approvalRequest())

        assertThat(result).isInstanceOf(PgResult.Unknown::class.java)
    }

    @Test
    fun `5xx가 반복되면 서킷이 열리고 이후 요청은 PG로 보내지 않는다`() {
        wireMock.stubFor(
            post(urlPathEqualTo(approvePath)).willReturn(
                aResponse().withStatus(500).withHeader("Content-Type", "application/json")
                    .withBody("""{"code":"FAILED_INTERNAL_SYSTEM_PROCESSING","message":"내부 시스템 처리 작업이 실패했습니다."}"""),
            ),
        )

        val firstFour = (1..4).map { gateway.approve(approvalRequest()) }
        val fifth = gateway.approve(approvalRequest())

        assertThat(firstFour).allMatch { it is PgResult.Unknown }
        assertThat(circuitBreaker().state).isEqualTo(CircuitBreaker.State.OPEN)
        assertThat(fifth).isInstanceOf(PgResult.NotSent::class.java)
        wireMock.verify(4, postRequestedFor(urlPathEqualTo(approvePath)))
    }

    @Test
    fun `주문 번호로 조회했는데 결제가 없으면 Declined다`() {
        wireMock.stubFor(
            get(urlPathEqualTo("/v1/payments/orders/order-404")).willReturn(
                aResponse().withStatus(404).withHeader("Content-Type", "application/json")
                    .withBody("""{"code":"NOT_FOUND_PAYMENT","message":"존재하지 않는 결제 정보 입니다."}"""),
            ),
        )

        val result = gateway.inquire(InquiryRequest("order-404", "idem-1", Instant.now()))

        assertThat(result).isEqualTo(PgResult.Declined("NOT_FOUND_PAYMENT", "존재하지 않는 결제 정보 입니다."))
    }

    @Test
    fun `결과 모름 취소는 취소를 다시 보내지 않고 paymentKey로 결제를 조회해 남은 금액을 돌려준다`() {
        wireMock.stubFor(
            get(urlPathEqualTo("/v1/payments/pk_1")).willReturn(
                okJson(
                    """{"paymentKey":"pk_1","orderId":"order-1","status":"PARTIAL_CANCELED","totalAmount":2500,"balanceAmount":1500,
                       "cancels":[{"cancelAmount":1000,"transactionKey":"tk_1","cancelStatus":"DONE","cancelRequestId":null}]}""",
                ),
            ),
        )

        val result = gateway.inquireCancel(CancelInquiryRequest("pk_1", "idem-cancel-1", Instant.now()))

        assertThat(result).isEqualTo(PgResult.Success(CancelCheck.Remaining(1500)))
        wireMock.verify(0, postRequestedFor(urlPathEqualTo("/v1/payments/pk_1/cancel")))
    }

    @Test
    fun `결제 조회 응답에 남은 금액이 없으면 판단하지 않도록 Unknown이다`() {
        wireMock.stubFor(
            get(urlPathEqualTo("/v1/payments/pk_1")).willReturn(okJson("""{"paymentKey":"pk_1","orderId":"order-1","status":"DONE","totalAmount":2500}""")),
        )

        val result = gateway.inquireCancel(CancelInquiryRequest("pk_1", "idem-cancel-1", Instant.now()))

        assertThat(result).isInstanceOf(PgResult.Unknown::class.java)
    }

    private fun circuitBreaker() = circuitBreakerRegistry.circuitBreaker(TossPaymentsGateway.CIRCUIT_BREAKER)

    private fun approvalRequest() =
        ApprovalRequest(
            orderId = "order-1",
            orderName = "휙 대여 요금",
            amount = 2500,
            billingKey = BillingKey("bk_test_123"),
            customerKey = "ck-1",
            idempotencyKey = "idem-1",
            requestedAt = Instant.now(),
        )
}
