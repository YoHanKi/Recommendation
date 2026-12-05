package com.whik.presentation.promotion

import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath
import com.github.tomakehurst.wiremock.client.WireMock.okJson
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import com.whik.ApiTestSupport
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.untilAsserted
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.get
import java.time.Duration

class PromotionApiTest : ApiTestSupport() {
    private val approvePath = urlPathMatching("/v1/billing/bk_[^/]+")

    @Test
    fun `가입하면 환영 쿠폰을 받고, 대여에 묶어 반납하면 할인된 금액으로 결제된다`() {
        createPolicy("""{"name":"첫 이용 잠금 해제 무료","discountType":"FREE_UNLOCK","issueType":"WELCOME","validDays":30}""")
        stubApprove(amount = 1650)
        val memberId = readyMember()
        val couponId = awaitCoupons(memberId, 1).first()

        val rentalId = postJson("/api/v1/rentals", """{"deviceId":${registerDevice()},"couponId":$couponId}""", memberId).read("$.rentalId").toLong()
        assertThat(couponStatus(couponId)).isEqualTo("RESERVED")
        clock.advance(Duration.ofMinutes(10).plusSeconds(30)) // 1,000 + 11분 × 150 = 2,650
        returnDevice(memberId, rentalId).andExpect {
            jsonPath("$.fare.discount") { value(1000) }
            jsonPath("$.fare.total") { value(1650) }
        }

        assertThat(couponStatus(couponId)).isEqualTo("USED")
        await atMost Duration.ofSeconds(10) untilAsserted { assertThat(paymentStatus(rentalId)).isEqualTo("APPROVED") }
        wireMock.verify(postRequestedFor(approvePath).withRequestBody(matchingJsonPath("$.amount", equalTo("1650"))))
    }

    @Test
    fun `전액 할인이면 PG를 부르지 않고 결제가 끝난다`() {
        createPolicy("""{"name":"5천원","discountType":"FIXED_AMOUNT","discountValue":5000,"issueType":"CODE","code":"FREE5000","validDays":7}""")
        val memberId = readyMember()
        val couponId = registerCoupon(memberId, "free5000").read("$.couponId").toLong()

        val rentalId = postJson("/api/v1/rentals", """{"deviceId":${registerDevice()},"couponId":$couponId}""", memberId).read("$.rentalId").toLong()
        returnDevice(memberId, rentalId).andExpect { jsonPath("$.fare.total") { value(0) } }

        await atMost Duration.ofSeconds(10) untilAsserted { assertThat(paymentStatus(rentalId)).isEqualTo("APPROVED") }
        wireMock.verify(0, postRequestedFor(approvePath))
    }

    @Test
    fun `최소 요금에 못 미치면 할인하지 않고 쿠폰이 돌아온다`() {
        createPolicy("""{"name":"1만원 이상","discountType":"FIXED_AMOUNT","discountValue":1000,"minFareAmount":10000,"issueType":"CODE","code":"OVER10K","validDays":7}""")
        val memberId = readyMember()
        val couponId = registerCoupon(memberId, "OVER10K").read("$.couponId").toLong()

        val rentalId = postJson("/api/v1/rentals", """{"deviceId":${registerDevice()},"couponId":$couponId}""", memberId).read("$.rentalId").toLong()
        returnDevice(memberId, rentalId).andExpect { jsonPath("$.fare.discount") { value(0) } }

        assertThat(couponStatus(couponId)).isEqualTo("AVAILABLE")
    }

    @Test
    fun `코드 쿠폰은 회원당 한도와 선착순 수량을 지킨다`() {
        createPolicy("""{"name":"선착순 1명","discountType":"FREE_UNLOCK","issueType":"CODE","code":"FIRST1","validDays":7,"totalQuantity":1}""")
        val first = join()
        val second = join(name = "김철수", phone = "01011112222")

        registerCoupon(first, "FIRST1").andExpect { status { isCreated() } }
        registerCoupon(first, "FIRST1").andExpect { jsonPath("$.code") { value("COUPON_ISSUE_LIMIT_EXCEEDED") } }
        registerCoupon(second, "FIRST1").andExpect { jsonPath("$.code") { value("COUPON_SOLD_OUT") } }
        registerCoupon(second, "NOPE").andExpect { status { isNotFound() } }
    }

    @Test
    fun `쓴 쿠폰, 만료된 쿠폰, 남의 쿠폰으로는 대여할 수 없다`() {
        createPolicy("""{"name":"7일","discountType":"FREE_UNLOCK","issueType":"CODE","code":"WEEK","validDays":7,"perMemberLimit":2}""")
        val memberId = readyMember()
        val other = readyMember(name = "김철수", phone = "01011112222")
        val couponId = registerCoupon(memberId, "WEEK").read("$.couponId").toLong()

        postJson("/api/v1/rentals", """{"deviceId":${registerDevice("WHIK-0001")},"couponId":$couponId}""", other)
            .andExpect { jsonPath("$.code") { value("COUPON_NOT_FOUND") } }

        val rentalId = postJson("/api/v1/rentals", """{"deviceId":${registerDevice("WHIK-0002")},"couponId":$couponId}""", memberId).read("$.rentalId").toLong()
        returnDevice(memberId, rentalId)
        awaitAsyncDone()
        jdbc.update("update rentals set status = 'PAID' where id = ?", rentalId) // 결제 결과와 무관하게 다음 대여를 할 수 있게
        postJson("/api/v1/rentals", """{"deviceId":${registerDevice("WHIK-0003")},"couponId":$couponId}""", memberId)
            .andExpect { jsonPath("$.code") { value("COUPON_NOT_USABLE") } }

        val second = registerCoupon(memberId, "WEEK").read("$.couponId").toLong()
        clock.advance(Duration.ofDays(8))
        mockMvc.get("/api/v1/members/me/coupons") { header("X-Member-Id", memberId) }.andExpect {
            jsonPath("$[0].couponId") { value(second) }
            jsonPath("$[0].status") { value("EXPIRED") }
        }
        postJson("/api/v1/rentals", """{"deviceId":${registerDevice("WHIK-0004")},"couponId":$second}""", memberId)
            .andExpect { jsonPath("$.code") { value("COUPON_NOT_USABLE") } }
    }

    @Test
    fun `초대받은 사람이 첫 대여를 반납하면 초대한 사람이 보상 쿠폰을 받는다`() {
        createPolicy("""{"name":"초대 보상 2천원","discountType":"FIXED_AMOUNT","discountValue":2000,"issueType":"REFERRAL_REWARD","validDays":30,"perMemberLimit":100}""")
        val inviter = join()
        val code = mockMvc.get("/api/v1/members/me/referral") { header("X-Member-Id", inviter) }.read("$.referralCode")

        postJson(
            "/api/v1/members",
            """{"identityToken":"fake:김철수:19950101:01011112222","agreedTerms":["SERVICE","PRIVACY_COLLECTION","LOCATION_BASED_SERVICE"],"referralCode":"${code.lowercase()}"}""",
        ).andExpect { status { isCreated() } }
        val invitee = jdbc.queryForObject("select max(id) from members", Long::class.java)!!
        registerLicense(invitee)
        registerCard(invitee)
        assertThat(myCouponIds(inviter)).isEmpty()

        val rentalId = rent(invitee, registerDevice())
        returnDevice(invitee, rentalId)

        assertThat(awaitCoupons(inviter, 1)).hasSize(1)
        mockMvc.get("/api/v1/members/me/referral") { header("X-Member-Id", inviter) }.andExpect {
            jsonPath("$.invitedCount") { value(1) }
            jsonPath("$.rewardedCount") { value(1) }
        }
    }

    @Test
    fun `없는 초대 코드로는 가입할 수 없다`() {
        postJson(
            "/api/v1/members",
            """{"identityToken":"fake:김철수:19950101:01011112222","agreedTerms":["SERVICE","PRIVACY_COLLECTION","LOCATION_BASED_SERVICE"],"referralCode":"NOTEXIST"}""",
        ).andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_REFERRAL_CODE") }
        }
        assertThat(jdbc.queryForObject("select count(*) from members", Int::class.java)).isZero()
    }

    @Test
    fun `쿠폰 정의 형식 검사`() {
        postJson("/api/v1/coupon-policies", """{"name":"x","discountType":"PERCENTAGE","discountValue":150,"issueType":"WELCOME","validDays":7}""")
            .andExpect { status { isBadRequest() } }
        postJson("/api/v1/coupon-policies", """{"name":"x","discountType":"FIXED_AMOUNT","discountValue":100,"issueType":"CODE","validDays":7}""")
            .andExpect { status { isBadRequest() } }
    }

    private fun createPolicy(json: String) {
        postJson("/api/v1/coupon-policies", json).andExpect { status { isCreated() } }
    }

    private fun registerCoupon(
        memberId: Long,
        code: String,
    ) = postJson("/api/v1/members/me/coupons", """{"code":"$code"}""", memberId)

    private fun myCouponIds(memberId: Long): List<Long> =
        jdbc.queryForList("select id from coupons where member_id = ? order by id", Long::class.java, memberId).filterNotNull()

    private fun awaitCoupons(
        memberId: Long,
        count: Int,
    ): List<Long> {
        await atMost Duration.ofSeconds(10) untilAsserted { assertThat(myCouponIds(memberId)).hasSize(count) }
        return myCouponIds(memberId)
    }

    private fun awaitAsyncDone() {
        await atMost Duration.ofSeconds(10) untilAsserted { assertThat(taskExecutor.activeCount).isZero() }
    }

    private fun couponStatus(couponId: Long): String = jdbc.queryForObject("select status from coupons where id = ?", String::class.java, couponId)!!

    private fun paymentStatus(rentalId: Long): String? =
        jdbc.queryForList("select status from payments where rental_id = ?", String::class.java, rentalId).firstOrNull()

    private fun stubApprove(amount: Long) {
        wireMock.stubFor(post(approvePath).willReturn(okJson("""{"paymentKey":"pk_1","orderId":"o","status":"DONE","totalAmount":$amount}""")))
    }
}
