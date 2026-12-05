package com.whik.application.promotion

import java.time.Instant

/** 프로모션 유스케이스 입력 */
class PromotionCommand private constructor() {
    /** @property discountType, issueType 도메인 enum 이름. 바꾸는 일은 서비스가 한다 */
    data class CreatePolicy(
        val name: String,
        val discountType: String,
        val discountValue: Long,
        val maxDiscountAmount: Long?,
        val minFareAmount: Long,
        val issueType: String,
        val code: String?,
        val issueStartAt: Instant?,
        val issueEndAt: Instant?,
        val validDays: Int,
        val totalQuantity: Int?,
        val perMemberLimit: Int,
    )
}
