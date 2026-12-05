package com.whik.presentation.member

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.equalToJson
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.whik.ApiTestSupport
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.delete

class PaymentMethodApiTest : ApiTestSupport() {
    @Test
    fun `토스 카드 등록 - 서버가 발급한 구매자 키로 빌링키를 받고 암호화해 저장한다`() {
        val memberId = join()

        val start = postJson("/api/v1/members/me/payment-methods/registrations", memberId = memberId)
        start.andExpect {
            status { isCreated() }
            jsonPath("$.pgProvider") { value("TOSS_PAYMENTS") }
            jsonPath("$.customerKey") { isNotEmpty() }
        }
        val customerKey = start.read("$.customerKey")
        val paymentMethodId = registerCard(memberId, billingKey = "bk_secret_value")

        val row = jdbc.queryForMap("select billing_key, card_last4, card_company from payment_methods where id = ?", paymentMethodId)
        assertThat(row["billing_key"] as String).startsWith("v2:").doesNotContain("bk_secret_value")
        assertThat(row["card_last4"]).isEqualTo("1234")
        wireMock.verify(
            postRequestedFor(urlPathEqualTo("/v1/billing/authorizations/issue"))
                .withHeader("Idempotency-Key", com.github.tomakehurst.wiremock.client.WireMock.matching("[0-9a-f]{32}"))
                .withRequestBody(equalToJson("""{"authKey":"auth-key","customerKey":"${'$'}{json-unit.any-string}"}""")),
        )
        assertThat(customerKey).hasSize(32)
    }

    @Test
    fun `끝난 등록에 다시 완료를 요청하면 404`() {
        val memberId = join()
        registerCard(memberId)

        postJson("/api/v1/members/me/payment-methods", """{"registrationId":1,"authToken":"auth-key"}""", memberId).andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("PAYMENT_METHOD_REGISTRATION_NOT_FOUND") }
        }
    }

    @Test
    fun `다른 회원의 등록 요청은 완료할 수 없다`() {
        val owner = join()
        val other = join(name = "김철수", phone = "01011112222")
        val registrationId = postJson("/api/v1/members/me/payment-methods/registrations", memberId = owner).read("$.registrationId")

        postJson("/api/v1/members/me/payment-methods", """{"registrationId":$registrationId,"authToken":"auth-key"}""", other)
            .andExpect { status { isNotFound() } }
    }

    @Test
    fun `PG가 발급을 거절하면 422이고 카드가 생기지 않는다`() {
        val memberId = join()
        wireMock.stubFor(
            post(urlPathEqualTo("/v1/billing/authorizations/issue")).willReturn(
                aResponse().withStatus(400).withHeader("Content-Type", "application/json")
                    .withBody("""{"code":"INVALID_CARD_NUMBER","message":"카드번호를 다시 확인해주세요."}"""),
            ),
        )
        val registrationId = postJson("/api/v1/members/me/payment-methods/registrations", memberId = memberId).read("$.registrationId")

        postJson("/api/v1/members/me/payment-methods", """{"registrationId":$registrationId,"authToken":"auth-key"}""", memberId).andExpect {
            status { isUnprocessableContent() }
            jsonPath("$.code") { value("PG_DECLINED") }
        }
        assertThat(jdbc.queryForObject("select count(*) from payment_methods", Int::class.java)).isZero()
    }

    @Test
    fun `카드를 삭제하면 빌링키와 카드 정보를 파기한다`() {
        val memberId = join()
        val paymentMethodId = registerCard(memberId)

        mockMvc.delete("/api/v1/members/me/payment-methods/$paymentMethodId") { header("X-Member-Id", memberId) }
            .andExpect { status { isNoContent() } }

        val row = jdbc.queryForMap("select status, billing_key, card_last4 from payment_methods where id = ?", paymentMethodId)
        assertThat(row["status"]).isEqualTo("DELETED")
        assertThat(row["billing_key"]).isNull()
        assertThat(row["card_last4"]).isNull()
    }

    @Test
    fun `토스 등록 시작은 PG를 호출하지 않는다`() {
        val memberId = join()

        postJson("/api/v1/members/me/payment-methods/registrations", memberId = memberId)

        assertThat(wireMock.allServeEvents).isEmpty()
    }
}
