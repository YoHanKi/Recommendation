package com.whik.domain.promotion

import com.whik.domain.pricing.Fare
import com.whik.domain.pricing.FarePolicy
import com.whik.domain.pricing.ItemDiscount
import java.time.Instant

/**
 * 반납 때 대여에 묶인 쿠폰으로 할인액을 정하고 쿠폰을 쓴다. 쿠폰(프로모션)과 요금(요금제)을 함께 보므로 정책 object로 둔다.
 *
 * - 할인은 이용권 할인 뒤 남은 금액에 적용하고, 그 금액을 넘지 않는다. 정률 할인은 원 미만을 버린다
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
        passDiscount: ItemDiscount = ItemDiscount.NONE,
    ): Long {
        val discount = discountFor(policy, fare, farePolicy, passDiscount)
        if (discount > 0) coupon.use(at) else coupon.release()
        return discount
    }

    /** @param passDiscount 이용권이 이미 깎은 항목. 잠금 해제·주행 N분 쿠폰은 그 항목에서 남은 만큼만 깎는다 */
    fun discountFor(
        policy: CouponPolicy,
        fare: Fare,
        farePolicy: FarePolicy,
        passDiscount: ItemDiscount = ItemDiscount.NONE,
    ): Long {
        val base = fare.afterPass()
        if (base < policy.minFareAmount) return 0
        val raw =
            when (policy.discountType) {
                DiscountType.FIXED_AMOUNT -> policy.discountValue
                DiscountType.PERCENTAGE -> (base * policy.discountValue / 100).let { pct -> policy.maxDiscountAmount?.let { minOf(pct, it) } ?: pct }
                DiscountType.FREE_UNLOCK -> fare.unlockFee - passDiscount.unlock
                DiscountType.FREE_RIDE_MINUTES -> minOf(policy.discountValue * farePolicy.perMinuteFee, fare.rideFee - passDiscount.ride)
            }
        return raw.coerceIn(0, base)
    }
}
