package com.whik.presentation.promotion

import com.whik.application.promotion.CouponService
import com.whik.support.web.CurrentMemberId
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/members/me/coupons")
class CouponController(
    private val couponService: CouponService,
) : CouponApiSpec {
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    override fun register(
        @CurrentMemberId memberId: Long,
        @Valid @RequestBody request: PromotionRequest.RegisterCoupon,
    ): PromotionResponse.Coupon = PromotionResponse.Coupon.from(couponService.registerByCode(memberId, request.code))

    @GetMapping
    override fun myCoupons(
        @CurrentMemberId memberId: Long,
    ): List<PromotionResponse.Coupon> = couponService.myCoupons(memberId).map(PromotionResponse.Coupon::from)
}
