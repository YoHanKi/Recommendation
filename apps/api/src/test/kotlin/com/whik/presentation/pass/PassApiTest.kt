package com.whik.presentation.pass

import com.whik.ApiTestSupport
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

class PassApiTest : ApiTestSupport() {
    @Test
    fun `이용권은 잠금 해제와 하루 무료 분을 깎고, 같은 날 두 번째 대여는 남은 무료 분만 쓴다`() {
        val memberId = readyMember()
        grant(memberId, product(freeUnlock = true, dailyFreeMinutes = 30))

        // 첫 대여 11분: 잠금 해제 1,000 + 11분 1,650 모두 이용권 → 0원
        val first = ride(memberId, "WHIK-0001", Duration.ofMinutes(10).plusSeconds(30))
        returnDevice(memberId, first).andExpect {
            jsonPath("$.fare.passDiscount") { value(2650) }
            jsonPath("$.fare.total") { value(0) }
        }
        settle(first)

        // 두 번째 대여 25분: 남은 19분만 무료 → 25분 3,750 - 19분 2,850 = 900원
        val second = ride(memberId, "WHIK-0002", Duration.ofMinutes(25))
        returnDevice(memberId, second).andExpect {
            jsonPath("$.fare.passDiscount") { value(1000 + 19 * 150) }
            jsonPath("$.fare.total") { value(900) }
        }
    }

    @Test
    fun `다음 날이면 무료 분이 다시 채워진다`() {
        val memberId = readyMember()
        grant(memberId, product(freeUnlock = false, dailyFreeMinutes = 10))
        val first = ride(memberId, "WHIK-0001", Duration.ofMinutes(10))
        returnDevice(memberId, first).andExpect { jsonPath("$.fare.passDiscount") { value(1500) } }
        settle(first)

        clock.advance(Duration.ofDays(1))
        val next = ride(memberId, "WHIK-0002", Duration.ofMinutes(5))
        returnDevice(memberId, next).andExpect { jsonPath("$.fare.passDiscount") { value(750) } }
    }

    @Test
    fun `이용권 뒤 남은 금액에 쿠폰을 쓰고, 이용권이 이미 무료로 한 잠금 해제 쿠폰은 돌려준다`() {
        postJson("/api/v1/coupon-policies", """{"name":"해제 무료","discountType":"FREE_UNLOCK","issueType":"CODE","code":"UNLOCK1","validDays":7}""")
        postJson("/api/v1/coupon-policies", """{"name":"500원","discountType":"FIXED_AMOUNT","discountValue":500,"issueType":"CODE","code":"WON500","validDays":7}""")
        val memberId = readyMember()
        grant(memberId, product(freeUnlock = true, dailyFreeMinutes = 0))
        val unlockCoupon = postJson("/api/v1/members/me/coupons", """{"code":"UNLOCK1"}""", memberId).read("$.couponId").toLong()

        val first = ride(memberId, "WHIK-0001", Duration.ofMinutes(10), unlockCoupon)
        returnDevice(memberId, first).andExpect {
            jsonPath("$.fare.passDiscount") { value(1000) }
            jsonPath("$.fare.discount") { value(0) }
            jsonPath("$.fare.total") { value(1500) }
        }
        assertThat(jdbc.queryForObject("select status from coupons where id = ?", String::class.java, unlockCoupon)).isEqualTo("AVAILABLE")
        settle(first)

        val wonCoupon = postJson("/api/v1/members/me/coupons", """{"code":"WON500"}""", memberId).read("$.couponId").toLong()
        val second = ride(memberId, "WHIK-0002", Duration.ofMinutes(10), wonCoupon)
        returnDevice(memberId, second).andExpect {
            jsonPath("$.fare.passDiscount") { value(1000) }
            jsonPath("$.fare.discount") { value(500) }
            jsonPath("$.fare.total") { value(1000) }
        }
    }

    @Test
    fun `유효한 이용권이 있으면 또 지급할 수 없고, 기간이 끝나면 혜택이 없다`() {
        val memberId = readyMember()
        val productId = product(freeUnlock = true, dailyFreeMinutes = 0, days = 1)
        grant(memberId, productId)

        postJson("/api/v1/members/$memberId/passes", """{"productId":$productId}""").andExpect { jsonPath("$.code") { value("PASS_ALREADY_ACTIVE") } }

        clock.advance(Duration.ofDays(1))
        val rentalId = ride(memberId, "WHIK-0001", Duration.ofMinutes(1))
        returnDevice(memberId, rentalId).andExpect { jsonPath("$.fare.passDiscount") { value(0) } }
    }

    private fun product(
        freeUnlock: Boolean,
        dailyFreeMinutes: Int,
        days: Int = 30,
    ): Long =
        postJson(
            "/api/v1/pass-products",
            """{"name":"30일 패스","durationDays":$days,"freeUnlock":$freeUnlock,"dailyFreeMinutes":$dailyFreeMinutes,"price":9900}""",
        ).read("$.productId").toLong()

    private fun grant(
        memberId: Long,
        productId: Long,
    ) {
        postJson("/api/v1/members/$memberId/passes", """{"productId":$productId}""").andExpect { status { isCreated() } }
    }

    private fun ride(
        memberId: Long,
        serial: String,
        duration: Duration,
        couponId: Long? = null,
    ): Long {
        val rentalId = rent(memberId, registerDevice(serial, longitude = 126.9780 + serial.takeLast(1).toInt() * 0.0001), couponId)
        clock.advance(duration)
        return rentalId
    }

    /** 결제 결과와 무관하게 다음 대여를 할 수 있게 */
    private fun settle(rentalId: Long) {
        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(10)).until { taskExecutor.activeCount == 0 }
        jdbc.update("update rentals set status = 'PAID' where id = ?", rentalId)
    }
}
