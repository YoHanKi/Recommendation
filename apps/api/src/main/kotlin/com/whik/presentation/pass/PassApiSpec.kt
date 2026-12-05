package com.whik.presentation.pass

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag

/** 이용권 API 문서. 구현은 [PassController] */
@Tag(name = "이용권", description = "기간 이용권 (잠금 해제 무료, 하루 N분 무료). 지금은 관리자 지급만, 구매는 결제 작업 때")
interface PassApiSpec {
    @Operation(summary = "이용권 상품 만들기 (관리자)")
    @ApiResponse(responseCode = "201", description = "만들어짐")
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST: 혜택이 없거나 값이 잘못됨")
    fun createProduct(request: PassRequest.CreateProduct): PassResponse.Product

    @Operation(
        summary = "이용권 지급 (관리자)",
        description = "지금부터 상품 기간만큼. 반납 때 혜택은 과금 시작 시각에 유효한 이용권으로 적용하고, 쿠폰은 이용권 할인 뒤 남은 금액에 적용한다.",
    )
    @ApiResponse(responseCode = "201", description = "지급됨")
    @ApiResponse(responseCode = "404", description = "MEMBER_NOT_FOUND, PASS_PRODUCT_NOT_FOUND")
    @ApiResponse(responseCode = "409", description = "PASS_ALREADY_ACTIVE")
    fun grant(
        memberId: Long,
        request: PassRequest.Grant,
    ): PassResponse.MemberPass

    @Operation(summary = "내 이용권", description = "최근 지급 순. valid는 지금 유효한지")
    @ApiResponse(responseCode = "200", description = "조회됨")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    fun myPasses(memberId: Long): List<PassResponse.MemberPass>
}
