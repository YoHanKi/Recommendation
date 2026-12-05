package com.whik.domain.promotion

import com.whik.domain.pricing.Fare
import com.whik.domain.pricing.FarePolicy
import java.time.Instant

/**
 * 반납 때 대여에 묶인 쿠폰으로 할인액을 정하고 쿠폰을 쓴다. 쿠폰(프로모션)과 요금(요금제)을 함께 보므로 정책 object로 둔다.
 *
 * - 할인액은 할인 전 요금을 넘지 않는다. 정률 할인은 원 미만을 버린다
 * - 할인 전 요금이 최소 요금보다 적거나 할인이 0원이면 쿠폰을 쓰지 않고 돌려준다
 */
object CouponRedemption {
    /** @return 할인액 (원) */
    fun redeem(
        coupon: Coupon,
        policy: CouponPolicy,
        fare: Fare,
        farePolicy: FarePolicy,
        at: Instant,
    ): Long {
        val discount = discountFor(policy, fare, farePolicy)
        if (discount > 0) coupon.use(at) else coupon.release()
        return discount
    }

    fun discountFor(
        policy: CouponPolicy,
        fare: Fare,
        farePolicy: FarePolicy,
    ): Long {
        val base = fare.subtotal()
        if (base < policy.minFareAmount) return 0
        val raw =
            when (policy.discountType) {
                DiscountType.FIXED_AMOUNT -> policy.discountValue
                DiscountType.PERCENTAGE -> (base * policy.discountValue / 100).let { pct -> policy.maxDiscountAmount?.let { minOf(pct, it) } ?: pct }
                DiscountType.FREE_UNLOCK -> fare.unlockFee
                DiscountType.FREE_RIDE_MINUTES -> minOf(policy.discountValue * farePolicy.perMinuteFee, fare.rideFee)
            }
        return raw.coerceIn(0, base)
    }
}
