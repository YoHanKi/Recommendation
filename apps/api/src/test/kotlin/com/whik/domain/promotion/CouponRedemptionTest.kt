package com.whik.domain.promotion

import com.whik.domain.pricing.Fare
import com.whik.domain.pricing.FarePolicy
import com.whik.support.error.ErrorCode
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class CouponRedemptionTest {
    private val now = Instant.parse("2026-12-05T03:00:00Z")
    private val farePolicy = FarePolicy(unlockFee = 1000, perMinuteFee = 150, nightSurchargePercent = 20, effectiveFrom = Instant.EPOCH)

    /** 잠금 해제 1,000 + 주행 1,650(11분) + 야간 330 = 2,980 */
    private val fare = Fare(unlockFee = 1000, rideFee = 1650, nightSurcharge = 330)

    private fun policy(
        type: DiscountType,
        value: Long = 0,
        max: Long? = null,
        minFare: Long = 0,
        totalQuantity: Int? = null,
        perMemberLimit: Int = 1,
    ) = CouponPolicy.create("쿠폰", type, value, max, minFare, IssueType.WELCOME, null, null, null, 30, totalQuantity, perMemberLimit, now)

    @Test
    fun `할인 방식별 할인액`() {
        assertThat(CouponRedemption.discountFor(policy(DiscountType.FIXED_AMOUNT, 1000), fare, farePolicy)).isEqualTo(1000)
        assertThat(CouponRedemption.discountFor(policy(DiscountType.FREE_UNLOCK), fare, farePolicy)).isEqualTo(1000)
        // 3분 × 150원 = 450원 (야간 할증은 그대로)
        assertThat(CouponRedemption.discountFor(policy(DiscountType.FREE_RIDE_MINUTES, 3), fare, farePolicy)).isEqualTo(450)
    }

    @Test
    fun `정률은 원 미만을 버리고 최대 할인액을 넘지 않는다`() {
        // 2,980 × 15% = 447원
        assertThat(CouponRedemption.discountFor(policy(DiscountType.PERCENTAGE, 15), fare, farePolicy)).isEqualTo(447)
        assertThat(CouponRedemption.discountFor(policy(DiscountType.PERCENTAGE, 50, max = 1000), fare, farePolicy)).isEqualTo(1000)
    }

    @Test
    fun `할인은 요금을 넘지 않고, 무료 분은 주행 요금을 넘지 않는다`() {
        assertThat(CouponRedemption.discountFor(policy(DiscountType.FIXED_AMOUNT, 10_000), fare, farePolicy)).isEqualTo(2980)
        assertThat(CouponRedemption.discountFor(policy(DiscountType.FREE_RIDE_MINUTES, 60), fare, farePolicy)).isEqualTo(1650)
    }

    @Test
    fun `최소 요금에 못 미치면 할인하지 않고 쿠폰을 돌려준다`() {
        val couponPolicy = policy(DiscountType.FIXED_AMOUNT, 1000, minFare = 5000)
        val coupon = couponPolicy.issue(1L, 0, now).apply { reserve(1L, 10L, now) }

        assertThat(CouponRedemption.redeem(coupon, couponPolicy, fare, farePolicy, now)).isZero()
        assertThat(coupon.status).isEqualTo(CouponStatus.AVAILABLE)
        assertThat(coupon.rentalId).isNull()
    }

    @Test
    fun `할인하면 쿠폰을 쓴다`() {
        val couponPolicy = policy(DiscountType.FREE_UNLOCK)
        val coupon = couponPolicy.issue(1L, 0, now).apply { reserve(1L, 10L, now) }

        CouponRedemption.redeem(coupon, couponPolicy, fare, farePolicy, now)

        assertThat(coupon.status).isEqualTo(CouponStatus.USED)
        assertThat(fare.withDiscount(1000).total).isEqualTo(1980)
    }

    @Test
    fun `회원당 한도와 선착순 수량`() {
        val limited = policy(DiscountType.FREE_UNLOCK, totalQuantity = 1, perMemberLimit = 1)
        limited.issue(1L, 0, now)

        assertThatThrownBy { limited.issue(1L, 1, now) }.extracting("errorCode").isEqualTo(ErrorCode.COUPON_ISSUE_LIMIT_EXCEEDED)
        assertThatThrownBy { limited.issue(2L, 0, now) }.extracting("errorCode").isEqualTo(ErrorCode.COUPON_SOLD_OUT)
    }

    @Test
    fun `만료된 쿠폰은 대여에 묶을 수 없고 화면에는 EXPIRED로 보인다`() {
        val coupon = policy(DiscountType.FREE_UNLOCK).issue(1L, 0, now)
        val later = now.plus(Duration.ofDays(30))

        assertThat(coupon.displayStatusAt(later)).isEqualTo("EXPIRED")
        assertThatThrownBy { coupon.reserve(1L, 10L, later) }.extracting("errorCode").isEqualTo(ErrorCode.COUPON_NOT_USABLE)
    }

    @Test
    fun `남의 쿠폰은 없는 것으로 다룬다`() {
        val coupon = policy(DiscountType.FREE_UNLOCK).issue(1L, 0, now)

        assertThatThrownBy { coupon.reserve(2L, 10L, now) }.extracting("errorCode").isEqualTo(ErrorCode.COUPON_NOT_FOUND)
    }

    @Test
    fun `이용권이 이미 깎은 항목은 쿠폰이 다시 깎지 않는다`() {
        val passCovered = com.whik.domain.pricing.ItemDiscount(unlock = 1000, ride = 300)
        val afterPass = fare.withPassDiscount(passCovered.total)

        assertThat(CouponRedemption.discountFor(policy(DiscountType.FREE_UNLOCK), afterPass, farePolicy, passCovered)).isZero()
        // 주행 1,650 중 300은 이용권이 깎았으니 남은 1,350까지만
        assertThat(CouponRedemption.discountFor(policy(DiscountType.FREE_RIDE_MINUTES, 60), afterPass, farePolicy, passCovered)).isEqualTo(1350)
        // 정액·정률은 이용권 할인 뒤 남은 금액(2,980 - 1,300 = 1,680) 기준
        assertThat(CouponRedemption.discountFor(policy(DiscountType.FIXED_AMOUNT, 5000), afterPass, farePolicy, passCovered)).isEqualTo(1680)
    }
}
