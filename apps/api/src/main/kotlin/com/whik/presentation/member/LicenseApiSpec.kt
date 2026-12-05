package com.whik.presentation.member

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag

/** 운전면허 API 문서. 구현은 [LicenseController] */
@Tag(name = "운전면허", description = "운전면허 등록과 진위 확인")
interface LicenseApiSpec {
    @Operation(
        summary = "운전면허 등록·진위 확인",
        description = "고유식별정보 처리에 동의해야 면허번호를 받는다. 진위 확인 결과가 유효하지 않아도 200으로 상태를 돌려준다 " +
            "(VERIFIED, EXPIRED, SUSPENDED_OR_REVOKED, VERIFICATION_FAILED). 다시 등록하면 갱신한다. 대여 자격은 대여 시점에 판단한다.",
    )
    @ApiResponse(responseCode = "200", description = "확인 결과 (유효하지 않아도 200)")
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST(면허번호 형식), UNIQUE_ID_CONSENT_REQUIRED")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    @ApiResponse(responseCode = "404", description = "MEMBER_NOT_FOUND")
    fun register(
        memberId: Long,
        request: MemberRequest.RegisterLicense,
    ): MemberResponse.License
}
