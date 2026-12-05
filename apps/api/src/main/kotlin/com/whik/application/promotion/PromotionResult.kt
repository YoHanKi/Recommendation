package com.whik.application.promotion

import com.whik.domain.promotion.Coupon
import com.whik.domain.promotion.CouponPolicy
import java.time.Instant

/** 프로모션 유스케이스 출력 */
class PromotionResult private constructor() {
    data class Policy(
        val policyId: Long,
        val name: String,
        val discountType: String,
        val discountValue: Long,
        val maxDiscountAmount: Long?,
        val minFareAmount: Long,
        val issueType: String,
        val code: String?,
        val validDays: Int,
        val totalQuantity: Int?,
        val issuedCount: Int,
    ) {
        companion object {
            fun from(p: CouponPolicy): Policy =
                Policy(
                    p.id, p.name, p.discountType.name, p.discountValue, p.maxDiscountAmount, p.minFareAmount,
                    p.issueType.name, p.code, p.validDays, p.totalQuantity, p.issuedCount,
                )
        }
    }

    /** @property status AVAILABLE, RESERVED, USED, EXPIRED */
    data class Coupon(
        val couponId: Long,
        val name: String,
        val discountType: String,
        val discountValue: Long,
        val maxDiscountAmount: Long?,
        val minFareAmount: Long,
        val status: String,
        val expiresAt: Instant,
    ) {
        companion object {
            fun of(
                coupon: com.whik.domain.promotion.Coupon,
                policy: CouponPolicy,
                now: Instant,
            ): Coupon =
                Coupon(
                    coupon.id, policy.name, policy.discountType.name, policy.discountValue, policy.maxDiscountAmount,
                    policy.minFareAmount, coupon.displayStatusAt(now), coupon.expiresAt,
                )
        }
    }

    /** @property invitedCount 내 코드로 가입한 사람 수, rewardedCount 그중 첫 대여를 마쳐 보상받은 수 */
    data class Referral(
        val referralCode: String,
        val invitedCount: Int,
        val rewardedCount: Int,
    )
}
