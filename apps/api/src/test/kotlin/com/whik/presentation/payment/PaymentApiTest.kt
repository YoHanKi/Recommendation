package com.whik.presentation.payment

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.equalToJson
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.matching
import com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath
import com.github.tomakehurst.wiremock.client.WireMock.okJson
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import com.whik.ApiTestSupport
import com.whik.application.payment.PaymentReconcileService
import com.whik.application.payment.PaymentService
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.untilAsserted
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.get
import java.sql.Timestamp
import java.time.Duration

class PaymentApiTest : ApiTestSupport() {
    @Autowired
    lateinit var paymentService: PaymentService

    @Autowired
    lateinit var reconcileService: PaymentReconcileService

    private val approvePath = urlPathMatching("/v1/billing/bk_[^/]+")

    @Test
    fun `반납하면 커밋 후 비동기로 승인되고 대여가 PAID가 된다`() {
        stubApprove(approved())
        val memberId = readyMember()
        val rentalId = rideAndReturn(memberId)

        awaitPayment(rentalId, "APPROVED")
        assertThat(rentalStatus(rentalId)).isEqualTo("PAID")
        wireMock.verify(
            postRequestedFor(approvePath)
                .withHeader("Idempotency-Key", matching("[0-9a-f]{32}"))
                .withRequestBody(matchingJsonPath("$.amount", equalTo("2650"))),
        )
        assertThat(jdbc.queryForList("select status from pg_transactions", String::class.java)).containsExactly("SUCCEEDED")
        mockMvc.get("/api/v1/rentals/$rentalId") { header("X-Member-Id", memberId) }.andExpect {
            jsonPath("$.status") { value("PAID") }
            jsonPath("$.payment.status") { value("APPROVED") }
            jsonPath("$.payment.amount") { value(2650) }
        }
    }

    @Test
    fun `카드가 거절되면 미납이 되어 새 대여가 막히고, 재결제는 새 주문 번호로 승인된다`() {
        stubApprove(declined())
        val memberId = readyMember()
        val rentalId = rideAndReturn(memberId)

        awaitPayment(rentalId, "FAILED")
        assertThat(rentalStatus(rentalId)).isEqualTo("PAYMENT_FAILED")
        postJson("/api/v1/rentals", """{"deviceId":${registerDevice("WHIK-0002")}}""", memberId)
            .andExpect { jsonPath("$.code") { value("UNPAID_RENTAL_EXISTS") } }

        stubApprove(approved())
        postJson("/api/v1/payments/${paymentId(rentalId)}/retry", memberId = memberId).andExpect {
            status { isOk() }
            jsonPath("$.status") { value("APPROVED") }
        }
        assertThat(rentalStatus(rentalId)).isEqualTo("PAID")
        val orderIds = jdbc.queryForList("select order_id from pg_transactions where type = 'APPROVAL'", String::class.java)
        assertThat(orderIds).hasSize(2).doesNotHaveDuplicates()
    }

    @Test
    fun `재결제도 거절되면 422로 알리고 미납 상태를 유지한다`() {
        stubApprove(declined())
        val memberId = readyMember()
        val rentalId = rideAndReturn(memberId)
        awaitPayment(rentalId, "FAILED")

        postJson("/api/v1/payments/${paymentId(rentalId)}/retry", memberId = memberId).andExpect {
            status { isUnprocessableContent() }
            jsonPath("$.code") { value("PG_DECLINED") }
        }
        assertThat(paymentStatus(rentalId)).isEqualTo("FAILED")
        assertThat(rentalStatus(rentalId)).isEqualTo("PAYMENT_FAILED")
    }

    @Test
    fun `응답 시간이 초과되면 결과 모름으로 두고, 다시 보내지 않고 조회로 확정한다`() {
        stubApprove(approved().withFixedDelay(2000)) // 테스트 read-timeout 1초
        val rentalId = rideAndReturn(readyMember())
        awaitPayment(rentalId, "UNKNOWN")

        val orderId = jdbc.queryForObject("select order_id from payments where rental_id = ?", String::class.java, rentalId)
        wireMock.stubFor(
            get(urlPathEqualTo("/v1/payments/orders/$orderId"))
                .willReturn(okJson("""{"paymentKey":"pk_1","orderId":"$orderId","status":"DONE","totalAmount":2650}""")),
        )
        assertThat(reconcileService.reconcileUnknown()).isEqualTo(1)

        assertThat(paymentStatus(rentalId)).isEqualTo("APPROVED")
        assertThat(rentalStatus(rentalId)).isEqualTo("PAID")
        wireMock.verify(1, postRequestedFor(approvePath))
    }

    @Test
    fun `승인 금액이 요청과 다르면 받아들이지 않고 망취소한다`() {
        stubApprove(approved(amount = 9999))
        stubCancel(okJson("""{"paymentKey":"pk_1","orderId":"o","status":"CANCELED","totalAmount":9999,"balanceAmount":0,"cancels":[{"cancelAmount":9999}]}"""))
        val rentalId = rideAndReturn(readyMember())

        await atMost Duration.ofSeconds(10) untilAsserted {
            assertThat(jdbc.queryForObject("select failure_code from payments where rental_id = ?", String::class.java, rentalId))
                .isEqualTo("AMOUNT_MISMATCH_CANCELED")
        }
        assertThat(paymentStatus(rentalId)).isEqualTo("FAILED")
        wireMock.verify(1, postRequestedFor(urlPathEqualTo("/v1/payments/pk_1/cancel")))
    }

    @Test
    fun `요청을 보내지 못한 결제(서킷 열림)는 READY로 남고 누락 스캔이 다시 승인한다`() {
        val memberId = readyMember() // 카드 등록(빌링키 발급)은 서킷을 열기 전에
        circuitBreakerRegistry.circuitBreaker("toss-payments").transitionToForcedOpenState()
        val rentalId = rideAndReturn(memberId)
        await atMost Duration.ofSeconds(10) untilAsserted {
            assertThat(jdbc.queryForList("select status from pg_transactions", String::class.java)).containsExactly("NOT_SENT")
        }
        assertThat(paymentStatus(rentalId)).isEqualTo("READY")

        circuitBreakerRegistry.circuitBreaker("toss-payments").reset()
        stubApprove(approved())
        clock.advance(Duration.ofMinutes(2))

        assertThat(paymentService.payMissedRentals()).isEqualTo(1)
        assertThat(paymentStatus(rentalId)).isEqualTo("APPROVED")
    }

    @Test
    fun `반납 이벤트가 사라져 결제가 없는 대여도 누락 스캔이 찾아 결제한다`() {
        stubApprove(approved(amount = 1150))
        val memberId = readyMember()
        val deviceId = registerDevice()
        val policyId = jdbc.queryForObject("select id from fare_policies", Long::class.java)
        val endedAt = Timestamp.from(clock.instant().minus(Duration.ofMinutes(2)))
        jdbc.update(
            """insert into rentals (member_id, device_id, fare_policy_id, status, requested_at, started_at, ended_at, start_latitude, start_longitude,
               end_latitude, end_longitude, fare_unlock_fee, fare_ride_fee, fare_night_surcharge, fare_discount, fare_pass_discount, fare_total)
               values (?, ?, ?, 'ENDED', ?, ?, ?, 37.5, 127.0, 37.5, 127.0, 1000, 150, 0, 0, 0, 1150)""",
            memberId, deviceId, policyId, endedAt, endedAt, endedAt,
        )
        val rentalId = jdbc.queryForObject("select id from rentals", Long::class.java)!!

        assertThat(paymentService.payMissedRentals()).isEqualTo(1)

        assertThat(paymentStatus(rentalId)).isEqualTo("APPROVED")
        assertThat(paymentService.payMissedRentals()).isZero()
    }

    @Test
    fun `부분 취소 후 남은 금액보다 많이 취소할 수 없고, 금액 없이 취소하면 남은 금액 전부를 취소한다`() {
        stubApprove(approved())
        val rentalId = rideAndReturn(readyMember())
        awaitPayment(rentalId, "APPROVED")
        val paymentId = paymentId(rentalId)
        stubCancel(okJson("""{"paymentKey":"pk_1","orderId":"o","status":"PARTIAL_CANCELED","totalAmount":2650,"balanceAmount":1650}"""))

        postJson("/api/v1/payments/$paymentId/cancel", """{"amount":1000,"reason":"고객 불편 보상"}""").andExpect {
            jsonPath("$.status") { value("PARTIAL_CANCELED") }
            jsonPath("$.balanceAmount") { value(1650) }
        }
        postJson("/api/v1/payments/$paymentId/cancel", """{"amount":2000,"reason":"초과"}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("CANCEL_AMOUNT_EXCEEDED") }
        }
        postJson("/api/v1/payments/$paymentId/cancel", """{"reason":"전액 환불"}""").andExpect {
            jsonPath("$.status") { value("CANCELED") }
            jsonPath("$.balanceAmount") { value(0) }
        }
        wireMock.verify(postRequestedFor(urlPathEqualTo("/v1/payments/pk_1/cancel")).withRequestBody(equalToJson("""{"cancelReason":"고객 불편 보상","cancelAmount":1000}""")))
        wireMock.verify(postRequestedFor(urlPathEqualTo("/v1/payments/pk_1/cancel")).withRequestBody(equalToJson("""{"cancelReason":"전액 환불","cancelAmount":1650}""")))
    }

    @Test
    fun `PG가 취소를 거절하면 예약한 잔액을 되돌린다`() {
        stubApprove(approved())
        val rentalId = rideAndReturn(readyMember())
        awaitPayment(rentalId, "APPROVED")
        stubCancel(
            aResponse().withStatus(400).withHeader("Content-Type", "application/json")
                .withBody("""{"code":"NOT_CANCELABLE_PAYMENT","message":"취소 할 수 없는 결제 입니다."}"""),
        )

        postJson("/api/v1/payments/${paymentId(rentalId)}/cancel", """{"amount":1000,"reason":"보상"}""").andExpect {
            status { isUnprocessableContent() }
        }
        val row = jdbc.queryForMap("select status, balance_amount from payments where rental_id = ?", rentalId)
        assertThat(row["status"]).isEqualTo("APPROVED")
        assertThat(row["balance_amount"]).isEqualTo(2650L)
    }

    /** 12:00 KST에 빌려 10분 30초 타고 반납: 1,000 + 11분 × 150 = 2,650원 */
    private fun rideAndReturn(memberId: Long): Long {
        val rentalId = rent(memberId, registerDevice())
        clock.advance(Duration.ofMinutes(10).plusSeconds(30))
        returnDevice(memberId, rentalId).andExpect { status { isOk() } }
        return rentalId
    }

    private fun stubApprove(response: ResponseDefinitionBuilder) {
        wireMock.stubFor(post(approvePath).willReturn(response))
    }

    private fun stubCancel(response: ResponseDefinitionBuilder) {
        wireMock.stubFor(post(urlPathEqualTo("/v1/payments/pk_1/cancel")).willReturn(response))
    }

    private fun approved(amount: Long = 2650): ResponseDefinitionBuilder =
        okJson("""{"paymentKey":"pk_1","orderId":"o","status":"DONE","totalAmount":$amount,"balanceAmount":$amount}""")

    private fun declined(): ResponseDefinitionBuilder =
        aResponse().withStatus(403).withHeader("Content-Type", "application/json")
            .withBody("""{"code":"REJECT_CARD_PAYMENT","message":"한도초과 혹은 잔액부족으로 결제에 실패했습니다."}""")

    private fun awaitPayment(
        rentalId: Long,
        status: String,
    ) {
        await atMost Duration.ofSeconds(10) untilAsserted { assertThat(paymentStatus(rentalId)).isEqualTo(status) }
    }

    private fun paymentStatus(rentalId: Long): String? =
        jdbc.queryForList("select status from payments where rental_id = ?", String::class.java, rentalId).firstOrNull()

    private fun paymentId(rentalId: Long): Long = jdbc.queryForObject("select id from payments where rental_id = ?", Long::class.java, rentalId)!!

    private fun rentalStatus(rentalId: Long): String = jdbc.queryForObject("select status from rentals where id = ?", String::class.java, rentalId)!!
}
