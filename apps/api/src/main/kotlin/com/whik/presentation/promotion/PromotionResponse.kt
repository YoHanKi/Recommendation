package com.whik.presentation.promotion

import com.whik.application.promotion.PromotionResult
import java.time.Instant

/** 프로모션 API 응답 */
class PromotionResponse private constructor() {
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
            fun from(r: PromotionResult.Policy): Policy =
                Policy(
                    r.policyId, r.name, r.discountType, r.discountValue, r.maxDiscountAmount, r.minFareAmount,
                    r.issueType, r.code, r.validDays, r.totalQuantity, r.issuedCount,
                )
        }
    }

    /** @property status AVAILABLE, RESERVED(대여에 묶임), USED, EXPIRED */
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
            fun from(r: PromotionResult.Coupon): Coupon =
                Coupon(r.couponId, r.name, r.discountType, r.discountValue, r.maxDiscountAmount, r.minFareAmount, r.status, r.expiresAt)
        }
    }

    data class Referral(
        val referralCode: String,
        val invitedCount: Int,
        val rewardedCount: Int,
    ) {
        companion object {
            fun from(r: PromotionResult.Referral): Referral = Referral(r.referralCode, r.invitedCount, r.rewardedCount)
        }
    }
}
