package com.whik.infrastructure.payment

import com.github.tomakehurst.wiremock.client.WireMock.equalToJson
import com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath
import com.github.tomakehurst.wiremock.client.WireMock.okJson
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.whik.domain.payment.Approval
import com.whik.domain.payment.ApprovalRequest
import com.whik.domain.payment.BillingKey
import com.whik.domain.payment.CancelCheck
import com.whik.domain.payment.CancelInquiryRequest
import com.whik.domain.payment.CancelRequest
import com.whik.domain.payment.Cancellation
import com.whik.domain.payment.PgResult
import com.whik.domain.payment.RegistrationStart
import com.whik.domain.payment.RegistrationStartRequest
import com.whik.infrastructure.payment.easypay.EasyPayGateway
import com.whik.support.crypto.HmacSha256
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Instant

class EasyPayGatewayTest : PgWireMockTestSupport() {
    @Autowired
    lateinit var gateway: EasyPayGateway

    private val secret = "easypay-test-secret"
    private val approvePath = "/api/trades/approval/batch"

    @Test
    fun `카드 등록 시작 - 빌키 발급 결제창(결제수단 81, 금액 0)을 요청해 등록창 주소를 받는다`() {
        wireMock.stubFor(
            post(urlPathEqualTo("/api/ep9/trades/webpay")).willReturn(
                okJson("""{"resCd":"0000","resMsg":"정상","authPageUrl":"https://testsp.easypay.co.kr/auth/abc"}"""),
            ),
        )

        val result = gateway.startBillingKeyRegistration(RegistrationStartRequest(orderId = "reg-order-1", customerKey = null))

        assertThat(result).isEqualTo(PgResult.Success(RegistrationStart(null, "https://testsp.easypay.co.kr/auth/abc")))
        wireMock.verify(
            postRequestedFor(urlPathEqualTo("/api/ep9/trades/webpay"))
                .withRequestBody(matchingJsonPath("$.payMethodTypeCode", com.github.tomakehurst.wiremock.client.WireMock.equalTo("81")))
                .withRequestBody(matchingJsonPath("$.amount", com.github.tomakehurst.wiremock.client.WireMock.equalTo("0")))
                .withRequestBody(matchingJsonPath("$.shopOrderNo", com.github.tomakehurst.wiremock.client.WireMock.equalTo("reg-order-1"))),
        )
    }

    @Test
    fun `승인 성공 - 메시지 인증 값이 맞으면 승인 결과를 돌려준다`() {
        val auth = HmacSha256.hex(secret, "PG0001|2500|20261204123000")
        wireMock.stubFor(
            post(urlPathEqualTo(approvePath)).willReturn(
                okJson(
                    """{"resCd":"0000","resMsg":"정상","pgCno":"PG0001","amount":2500,
                       "transactionDate":"20261204123000","msgAuthValue":"$auth"}""",
                ),
            ),
        )

        val result = gateway.approve(approvalRequest())

        assertThat(result).isEqualTo(PgResult.Success(Approval("PG0001", 2500)))
        wireMock.verify(
            postRequestedFor(urlPathEqualTo(approvePath))
                .withRequestBody(matchingJsonPath("$.shopTransactionId", com.github.tomakehurst.wiremock.client.WireMock.equalTo("idem-1")))
                .withRequestBody(matchingJsonPath("$.payMethodInfo.billKeyMethodInfo.batchKey", com.github.tomakehurst.wiremock.client.WireMock.equalTo("batch-key-1"))),
        )
    }

    @Test
    fun `메시지 인증 값이 다르면 응답을 믿지 않고 Unknown으로 둔다`() {
        wireMock.stubFor(
            post(urlPathEqualTo(approvePath)).willReturn(
                okJson(
                    """{"resCd":"0000","resMsg":"정상","pgCno":"PG0001","amount":2500,
                       "transactionDate":"20261204123000","msgAuthValue":"forged"}""",
                ),
            ),
        )

        val result = gateway.approve(approvalRequest())

        assertThat(result).isEqualTo(PgResult.Unknown("응답 메시지 인증 실패"))
    }

    @Test
    fun `resCd가 0000이 아니면 Declined다`() {
        wireMock.stubFor(post(urlPathEqualTo(approvePath)).willReturn(okJson("""{"resCd":"3001","resMsg":"한도 초과"}""")))

        val result = gateway.approve(approvalRequest())

        assertThat(result).isEqualTo(PgResult.Declined("3001", "한도 초과"))
    }

    @Test
    fun `부분 취소는 거래 번호와 요청 키로 만든 메시지 인증 값을 보낸다`() {
        wireMock.stubFor(
            post(urlPathEqualTo("/api/trades/revise")).willReturn(
                okJson("""{"resCd":"0000","resMsg":"정상","cancelPgCno":"PG0002","cancelAmount":1000,"remainAmount":1500}"""),
            ),
        )

        val result = gateway.cancel(CancelRequest("PG0001", 1000, "요금 조정", "idem-cancel-1", Instant.now()))

        assertThat(result).isEqualTo(PgResult.Success(Cancellation(1000, 1500)))
        wireMock.verify(
            postRequestedFor(urlPathEqualTo("/api/trades/revise")).withRequestBody(
                equalToJson(
                    """{"mallId":"T0000001","shopTransactionId":"idem-cancel-1","pgCno":"PG0001","reviseTypeCode":"32",
                       "msgAuthValue":"${HmacSha256.hex(secret, "PG0001|idem-cancel-1")}","amount":1000,"reviseMessage":"요금 조정"}""",
                    true,
                    true,
                ),
            ),
        )
    }

    @Test
    fun `결과 모름 취소는 취소 요청 키와 요청 날짜로 거래 상태를 조회하고, 취소 거래가 있으면 Applied다`() {
        wireMock.stubFor(
            post(urlPathEqualTo("/api/trades/retrieveTransaction")).willReturn(
                okJson("""{"resCd":"0000","resMsg":"정상","shopTransactionId":"idem-cancel-1","cancelPgCno":"PG0002","cancelAmount":1000,"statusCode":"TS06"}"""),
            ),
        )

        val result = gateway.inquireCancel(CancelInquiryRequest("PG0001", "idem-cancel-1", Instant.parse("2026-12-04T15:30:00Z")))

        assertThat(result).isEqualTo(PgResult.Success(CancelCheck.Applied(1000)))
        wireMock.verify(
            postRequestedFor(urlPathEqualTo("/api/trades/retrieveTransaction")).withRequestBody(
                equalToJson("""{"mallId":"T0000001","shopTransactionId":"idem-cancel-1","transactionDate":"20261205"}"""),
            ),
        )
        wireMock.verify(0, postRequestedFor(urlPathEqualTo("/api/trades/revise")))
    }

    @Test
    fun `취소 거래를 찾지 못하면 취소되지 않았다는 증거로 쓰지 않고 Unknown으로 둔다`() {
        // "거래 없음" resCd는 KICC 문서에 없다. 어떤 실패 코드든 반영 안 됨으로 판단하지 않는다
        wireMock.stubFor(post(urlPathEqualTo("/api/trades/retrieveTransaction")).willReturn(okJson("""{"resCd":"R999","resMsg":"거래 없음"}""")))

        val result = gateway.inquireCancel(CancelInquiryRequest("PG0001", "idem-cancel-1", Instant.now()))

        assertThat(result).isInstanceOf(PgResult.Unknown::class.java)
    }

    private fun approvalRequest() =
        ApprovalRequest(
            orderId = "order-1",
            orderName = "휙 대여 요금",
            amount = 2500,
            billingKey = BillingKey("batch-key-1"),
            customerKey = null,
            idempotencyKey = "idem-1",
            requestedAt = Instant.now(),
        )
}
