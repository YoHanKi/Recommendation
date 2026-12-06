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

    // ---------- 승인 후 실패: 정방향 복구 ----------

    @Test
    fun `승인됐는데 결과 반영이 실패하면 망취소하지 않고 IN_PROGRESS로 남겼다가, 대사가 조회로 승인을 확정한다`() {
        stubApprove(approved())
        val memberId = readyMember()
        // 결과 반영(트랜잭션 3)의 DB 장애를 흉내 낸다: 결제를 APPROVED로 바꾸는 UPDATE를 실패시킨다
        jdbc.execute(
            """create function fail_payment_approval() returns trigger as $$
               begin raise exception 'simulated failure while recording approval'; end $$ language plpgsql""",
        )
        jdbc.execute(
            """create trigger fail_payment_approval before update on payments
               for each row when (new.status = 'APPROVED') execute function fail_payment_approval()""",
        )
        val rentalId =
            try {
                rideAndReturn(memberId).also { rentalId ->
                    await atMost Duration.ofSeconds(10) untilAsserted {
                        wireMock.verify(1, postRequestedFor(approvePath))
                        assertThat(taskExecutor.activeCount).isZero()
                    }
                    assertThat(paymentStatus(rentalId)).isEqualTo("IN_PROGRESS")
                }
            } finally {
                jdbc.execute("drop trigger if exists fail_payment_approval on payments")
                jdbc.execute("drop function if exists fail_payment_approval()")
            }
        wireMock.verify(0, postRequestedFor(anyCancelPath))
        assertThat(jdbc.queryForList("select status from pg_transactions", String::class.java)).containsExactly("REQUESTED")
        assertThat(rentalStatus(rentalId)).isEqualTo("ENDED")

        stubInquiry(rentalId, amount = 2650)
        assertThat(reconcileService.reconcileUnknown()).`as`("멈춘 지 2분이 지나기 전에는 대사하지 않는다").isZero()
        clock.advance(Duration.ofMinutes(3))
        assertThat(reconcileService.reconcileUnknown()).isEqualTo(1)

        assertThat(paymentStatus(rentalId)).isEqualTo("APPROVED")
        assertThat(rentalStatus(rentalId)).isEqualTo("PAID")
        assertThat(jdbc.queryForList("select status from pg_transactions", String::class.java)).containsExactly("SUCCEEDED")
        wireMock.verify(1, postRequestedFor(approvePath))
        wireMock.verify(0, postRequestedFor(anyCancelPath))
    }

    @Test
    fun `대사 조회 결과 승인 금액이 요청과 다르면 망취소한다`() {
        stubApprove(approved().withFixedDelay(2000)) // 테스트 read-timeout 1초
        val rentalId = rideAndReturn(readyMember())
        awaitPayment(rentalId, "UNKNOWN")
        stubInquiry(rentalId, amount = 9999)
        stubCancel(okJson("""{"paymentKey":"pk_1","orderId":"o","status":"CANCELED","totalAmount":9999,"balanceAmount":0,"cancels":[{"cancelAmount":9999}]}"""))

        assertThat(reconcileService.reconcileUnknown()).isEqualTo(1)

        val row = jdbc.queryForMap("select status, failure_code from payments where rental_id = ?", rentalId)
        assertThat(row["status"]).isEqualTo("FAILED")
        assertThat(row["failure_code"]).isEqualTo("AMOUNT_MISMATCH_CANCELED")
        assertThat(rentalStatus(rentalId)).isEqualTo("PAYMENT_FAILED")
        wireMock.verify(1, postRequestedFor(urlPathEqualTo("/v1/payments/pk_1/cancel")).withRequestBody(equalToJson("""{"cancelReason":"승인 금액 불일치 망취소"}""")))
        assertThat(jdbc.queryForObject("select status from pg_transactions where type = 'NET_CANCEL'", String::class.java)).isEqualTo("SUCCEEDED")
    }

    // ---------- 결과 모름 취소 대사 (토스: 결제 조회의 남은 금액과 비교) ----------

    @Test
    fun `결과 모름 부분 취소 - PG 남은 금액이 예약 뒤 잔액과 같으면 취소 성공으로 확정한다`() {
        val paymentId = approvedThenUnknownPartialCancel()
        stubPaymentLookup(balanceAmount = 1650)

        assertThat(reconcileService.reconcileUnknownCancels()).isEqualTo(1)

        assertPayment(paymentId, "PARTIAL_CANCELED", 1650)
        assertThat(cancelTransactionStatus()).isEqualTo("SUCCEEDED")
        wireMock.verify(1, postRequestedFor(anyCancelPath))
        assertThat(reconcileService.reconcileUnknownCancels()).`as`("확정된 취소는 다시 조회하지 않는다").isZero()
    }

    @Test
    fun `결과 모름 부분 취소 - PG 남은 금액이 취소 전 그대로면 예약을 되돌려 다시 취소할 수 있게 한다`() {
        val paymentId = approvedThenUnknownPartialCancel()
        stubPaymentLookup(balanceAmount = 2650)

        assertThat(reconcileService.reconcileUnknownCancels()).isEqualTo(1)

        assertPayment(paymentId, "APPROVED", 2650)
        assertThat(cancelTransactionStatus()).isEqualTo("DECLINED")
        wireMock.verify(1, postRequestedFor(anyCancelPath))
    }

    @Test
    fun `결과 모름 부분 취소 - PG 남은 금액이 어느 쪽과도 맞지 않으면 그대로 두고 다음에 다시 조회한다`() {
        val paymentId = approvedThenUnknownPartialCancel()
        stubPaymentLookup(balanceAmount = 2000)

        assertThat(reconcileService.reconcileUnknownCancels()).isEqualTo(1)

        assertPayment(paymentId, "APPROVED", 1650)
        assertThat(cancelTransactionStatus()).isEqualTo("UNKNOWN")
        assertThat(reconcileService.reconcileUnknownCancels()).isEqualTo(1)
        wireMock.verify(1, postRequestedFor(anyCancelPath))
    }

    @Test
    fun `보내는 중 멈춘 취소(REQUESTED)는 2분이 지난 뒤 같은 방식으로 확정한다`() {
        val paymentId = approvedThenUnknownPartialCancel()
        // 취소 요청을 기록하고 PG 호출 중 서버가 죽은 상태를 흉내 낸다
        jdbc.update("update pg_transactions set status = 'REQUESTED', result_message = null, responded_at = null where type = 'CANCEL'")
        stubPaymentLookup(balanceAmount = 1650)

        assertThat(reconcileService.reconcileUnknownCancels()).isZero()
        clock.advance(Duration.ofMinutes(3))
        assertThat(reconcileService.reconcileUnknownCancels()).isEqualTo(1)

        assertPayment(paymentId, "PARTIAL_CANCELED", 1650)
        assertThat(cancelTransactionStatus()).isEqualTo("SUCCEEDED")
    }

    /** 2,650원 승인 뒤 1,000원 부분 취소를 보냈는데 응답 시간이 초과됐다. 결제 ID를 돌려준다 */
    private fun approvedThenUnknownPartialCancel(): Long {
        stubApprove(approved())
        val rentalId = rideAndReturn(readyMember())
        awaitPayment(rentalId, "APPROVED")
        val paymentId = paymentId(rentalId)
        stubCancel(okJson("""{"paymentKey":"pk_1","orderId":"o","status":"PARTIAL_CANCELED","totalAmount":2650,"balanceAmount":1650}""").withFixedDelay(2000))

        postJson("/api/v1/payments/$paymentId/cancel", """{"amount":1000,"reason":"고객 불편 보상"}""").andExpect {
            status { isServiceUnavailable() }
            jsonPath("$.code") { value("PG_RESULT_UNKNOWN") }
        }
        assertPayment(paymentId, "APPROVED", 1650)
        assertThat(cancelTransactionStatus()).isEqualTo("UNKNOWN")
        return paymentId
    }

    private fun stubInquiry(
        rentalId: Long,
        amount: Long,
    ) {
        val orderId = jdbc.queryForObject("select order_id from payments where rental_id = ?", String::class.java, rentalId)
        wireMock.stubFor(
            get(urlPathEqualTo("/v1/payments/orders/$orderId"))
                .willReturn(okJson("""{"paymentKey":"pk_1","orderId":"$orderId","status":"DONE","totalAmount":$amount,"balanceAmount":$amount}""")),
        )
    }

    private fun stubPaymentLookup(balanceAmount: Long) {
        wireMock.stubFor(
            get(urlPathEqualTo("/v1/payments/pk_1")).willReturn(
                okJson("""{"paymentKey":"pk_1","orderId":"o","status":"PARTIAL_CANCELED","totalAmount":2650,"balanceAmount":$balanceAmount}"""),
            ),
        )
    }

    private fun assertPayment(
        paymentId: Long,
        status: String,
        balanceAmount: Long,
    ) {
        val row = jdbc.queryForMap("select status, balance_amount from payments where id = ?", paymentId)
        assertThat(row["status"]).isEqualTo(status)
        assertThat(row["balance_amount"]).isEqualTo(balanceAmount)
    }

    private fun cancelTransactionStatus(): String = jdbc.queryForObject("select status from pg_transactions where type = 'CANCEL'", String::class.java)!!

    private val anyCancelPath = urlPathMatching("/v1/payments/[^/]+/cancel")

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
