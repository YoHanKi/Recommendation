package com.whik.presentation.promotion

import com.whik.application.promotion.PromotionCommand
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.PositiveOrZero
import jakarta.validation.constraints.Size
import java.time.Instant

/** 프로모션 API 요청 */
class PromotionRequest private constructor() {
    /**
     * @property discountType FIXED_AMOUNT(원), PERCENTAGE(%), FREE_UNLOCK, FREE_RIDE_MINUTES(분)
     * @property discountValue 할인 방식에 따라 원·%·분. FREE_UNLOCK은 무시
     * @property maxDiscountAmount PERCENTAGE의 최대 할인액
     * @property issueType WELCOME(가입 자동), CODE(코드 입력), REFERRAL_REWARD(초대 보상)
     * @property code CODE에만. 대소문자 구분 없이 대문자로 저장
     * @property totalQuantity 선착순 총수량. 없으면 무제한
     */
    data class CreatePolicy(
        @field:NotBlank @field:Size(max = 100) val name: String,
        @field:NotBlank val discountType: String,
        @field:PositiveOrZero val discountValue: Long = 0,
        @field:Positive val maxDiscountAmount: Long? = null,
        @field:PositiveOrZero val minFareAmount: Long = 0,
        @field:NotBlank val issueType: String,
        @field:Size(min = 4, max = 40) val code: String? = null,
        val issueStartAt: Instant? = null,
        val issueEndAt: Instant? = null,
        @field:NotNull @field:Positive val validDays: Int?,
        @field:Positive val totalQuantity: Int? = null,
        @field:Positive val perMemberLimit: Int = 1,
    ) {
        fun toCommand(): PromotionCommand.CreatePolicy =
            PromotionCommand.CreatePolicy(
                name, discountType, discountValue, maxDiscountAmount, minFareAmount, issueType, code,
                issueStartAt, issueEndAt, validDays!!, totalQuantity, perMemberLimit,
            )
    }

    data class RegisterCoupon(
        @field:NotBlank @field:Size(max = 40) val code: String,
    )
}
