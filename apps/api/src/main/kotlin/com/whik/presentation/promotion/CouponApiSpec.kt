package com.whik.presentation.promotion

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag

/** 내 쿠폰 API 문서. 구현은 [CouponController] */
@Tag(name = "쿠폰", description = "쿠폰 코드 등록과 내 쿠폰. 쿠폰은 대여 시작 때 고르고(couponId) 반납 때 할인된다")
interface CouponApiSpec {
    @Operation(summary = "쿠폰 코드 등록", description = "코드형 쿠폰을 받는다. 발급 기간, 선착순 수량, 회원당 한도를 확인한다.")
    @ApiResponse(responseCode = "201", description = "받음")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    @ApiResponse(responseCode = "404", description = "COUPON_CODE_NOT_FOUND")
    @ApiResponse(responseCode = "409", description = "COUPON_NOT_ISSUABLE, COUPON_ISSUE_LIMIT_EXCEEDED, COUPON_SOLD_OUT, DUPLICATE_REQUEST(동시 요청)")
    fun register(
        memberId: Long,
        request: PromotionRequest.RegisterCoupon,
    ): PromotionResponse.Coupon

    @Operation(summary = "내 쿠폰", description = "받은 쿠폰 전체 (최근 순). 상태: AVAILABLE, RESERVED(대여에 묶임), USED, EXPIRED")
    @ApiResponse(responseCode = "200", description = "조회됨")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    fun myCoupons(memberId: Long): List<PromotionResponse.Coupon>
}
