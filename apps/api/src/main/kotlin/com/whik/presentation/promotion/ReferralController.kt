package com.whik.presentation.promotion

import com.whik.application.promotion.ReferralService
import com.whik.support.web.CurrentMemberId
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/members/me/referral")
class ReferralController(
    private val referralService: ReferralService,
) : ReferralApiSpec {
    @GetMapping
    override fun myReferral(
        @CurrentMemberId memberId: Long,
    ): PromotionResponse.Referral = PromotionResponse.Referral.from(referralService.myReferral(memberId))
}
