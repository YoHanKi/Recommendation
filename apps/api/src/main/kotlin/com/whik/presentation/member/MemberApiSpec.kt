package com.whik.presentation.member

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag

/** 회원 API 문서. 구현은 [MemberController] */
@Tag(name = "회원", description = "가입과 내 정보. 개인정보는 마스킹한 값만 응답한다")
interface MemberApiSpec {
    @Operation(
        summary = "가입",
        description = "본인확인기관 인증 결과 토큰으로 가입한다. 필수 약관: SERVICE, PRIVACY_COLLECTION, LOCATION_BASED_SERVICE. " +
            "만 16세 이상, 같은 사람(CI)은 한 번만 가입할 수 있다. 개발 환경의 가짜 본인확인기관 토큰 형식: fake:{이름}:{yyyyMMdd}:{휴대폰}",
    )
    @ApiResponse(responseCode = "201", description = "가입됨")
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST, IDENTITY_VERIFICATION_FAILED, REQUIRED_TERMS_NOT_AGREED, INVALID_REFERRAL_CODE")
    @ApiResponse(responseCode = "403", description = "UNDER_AGE")
    @ApiResponse(responseCode = "409", description = "ALREADY_JOINED")
    fun join(request: MemberRequest.Join): MemberResponse.Detail

    @Operation(summary = "내 정보", description = "이름·휴대폰 번호는 마스킹한 값만 돌려준다.")
    @ApiResponse(responseCode = "200", description = "조회됨")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    @ApiResponse(responseCode = "404", description = "MEMBER_NOT_FOUND")
    fun me(memberId: Long): MemberResponse.Detail
}
