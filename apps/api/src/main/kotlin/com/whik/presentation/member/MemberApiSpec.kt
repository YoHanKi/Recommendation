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
    @ApiResponse(responseCode = "409", description = "ALREADY_JOINED, REJOIN_RESTRICTED(탈퇴 후 30일 안)")
    fun join(request: MemberRequest.Join): MemberResponse.Detail

    @Operation(summary = "내 정보", description = "이름·휴대폰 번호는 마스킹한 값만 돌려준다.")
    @ApiResponse(responseCode = "200", description = "조회됨")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    @ApiResponse(responseCode = "404", description = "MEMBER_NOT_FOUND")
    fun me(memberId: Long): MemberResponse.Detail

    @Operation(
        summary = "탈퇴",
        description = "본인인증 정보(CI·이름·생년월일·휴대폰)·면허·카드(빌링키)를 바로 파기하고 약관 동의를 철회한다. " +
            "대여·결제 기록은 5년 보관한다(개인정보 없이 회원 ID만). 재가입 제한을 위해 CI의 블라인드 인덱스만 30일 남긴다.",
    )
    @ApiResponse(responseCode = "204", description = "탈퇴됨")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    @ApiResponse(responseCode = "404", description = "MEMBER_NOT_FOUND: 없거나 이미 탈퇴함")
    @ApiResponse(responseCode = "409", description = "WITHDRAWAL_BLOCKED: 이용 중이거나 결제가 끝나지 않은 대여가 있다")
    fun withdraw(memberId: Long)
}
