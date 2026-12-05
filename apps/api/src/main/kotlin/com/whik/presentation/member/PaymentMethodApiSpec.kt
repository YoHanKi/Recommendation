package com.whik.presentation.member

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag

/** 결제 카드 API 문서. 구현은 [PaymentMethodController] */
@Tag(name = "결제 카드", description = "카드 등록(PG 빌링키 발급)과 삭제. 카드번호는 서버가 받지 않는다")
interface PaymentMethodApiSpec {
    @Operation(
        summary = "카드 등록 시작",
        description = "등록 시도를 만들고 어느 PG의 등록창을 어떻게 열지 알려 준다. 토스: customerKey로 SDK 등록창, 이지페이: authPageUrl을 연다.",
    )
    @ApiResponse(responseCode = "201", description = "등록 시작됨")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    @ApiResponse(responseCode = "404", description = "MEMBER_NOT_FOUND")
    @ApiResponse(responseCode = "422", description = "PG_DECLINED")
    @ApiResponse(responseCode = "503", description = "PG_UNAVAILABLE, PG_RESULT_UNKNOWN")
    fun startRegistration(memberId: Long): MemberResponse.CardRegistration

    @Operation(
        summary = "카드 등록 완료",
        description = "등록창이 돌려준 인증 값(토스 authKey, 이지페이 authorizationId)과 등록 시작 때 받은 registrationId로 빌링키를 발급받는다.",
    )
    @ApiResponse(responseCode = "201", description = "등록됨")
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    @ApiResponse(responseCode = "404", description = "PAYMENT_METHOD_REGISTRATION_NOT_FOUND: 없거나, 남의 것이거나, 이미 끝난 등록")
    @ApiResponse(responseCode = "422", description = "PG_DECLINED")
    @ApiResponse(responseCode = "503", description = "PG_UNAVAILABLE, PG_RESULT_UNKNOWN")
    fun complete(
        memberId: Long,
        request: MemberRequest.CompleteCardRegistration,
    ): MemberResponse.Card

    @Operation(summary = "카드 삭제", description = "빌링키와 카드 정보를 파기한다. 지난 결제 기록은 남는다.")
    @ApiResponse(responseCode = "204", description = "삭제됨")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    @ApiResponse(responseCode = "404", description = "PAYMENT_METHOD_NOT_FOUND")
    fun delete(
        memberId: Long,
        paymentMethodId: Long,
    )
}
