package com.whik.presentation.promotion

import com.whik.application.promotion.CouponPolicyService
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/coupon-policies")
class CouponPolicyController(
    private val couponPolicyService: CouponPolicyService,
) : CouponPolicyApiSpec {
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    override fun create(
        @Valid @RequestBody request: PromotionRequest.CreatePolicy,
    ): PromotionResponse.Policy = PromotionResponse.Policy.from(couponPolicyService.create(request.toCommand()))
}
