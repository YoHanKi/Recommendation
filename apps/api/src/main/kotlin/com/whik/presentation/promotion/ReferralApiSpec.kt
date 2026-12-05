package com.whik.presentation.promotion

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag

/** 친구 초대 API 문서. 구현은 [ReferralController] */
@Tag(name = "친구 초대", description = "가입할 때 초대 코드를 넣으면, 그 사람이 첫 대여를 반납했을 때 초대한 사람에게 보상 쿠폰을 준다")
interface ReferralApiSpec {
    @Operation(summary = "내 초대 코드와 현황")
    @ApiResponse(responseCode = "200", description = "조회됨")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    @ApiResponse(responseCode = "404", description = "MEMBER_NOT_FOUND")
    fun myReferral(memberId: Long): PromotionResponse.Referral
}
