package com.whik.presentation.penalty

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag

/** 패널티·이용 정지 API 문서. 구현은 [PenaltyController] */
@Tag(name = "패널티·이용 정지", description = "위반 기록(관리자)과 자동·수동 이용 정지. 기본 기준: 90일 안에 위반 3회면 30일 정지")
interface PenaltyApiSpec {
    @Operation(
        summary = "위반 기록 (관리자)",
        description = "대여 건에 위반을 기록한다. 금액은 청구 대기로만 남는다. 기준을 넘으면 그 회원을 자동으로 정지하고 정지 끝 시각을 돌려준다.",
    )
    @ApiResponse(responseCode = "201", description = "기록됨")
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST: 알 수 없는 위반 종류")
    @ApiResponse(responseCode = "404", description = "RENTAL_NOT_FOUND, MEMBER_NOT_FOUND")
    fun issue(request: PenaltyRequest.Issue): PenaltyResponse.Issued

    @Operation(summary = "내 위반 내역", description = "최근 순")
    @ApiResponse(responseCode = "200", description = "조회됨")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    fun myPenalties(memberId: Long): List<PenaltyResponse.Detail>

    @Operation(summary = "이용 정지 (관리자)", description = "지금부터 days일 동안 정지한다. 기간이 지나면 자동으로 이용할 수 있다.")
    @ApiResponse(responseCode = "200", description = "정지됨")
    @ApiResponse(responseCode = "404", description = "MEMBER_NOT_FOUND")
    fun suspend(
        memberId: Long,
        request: PenaltyRequest.Suspend,
    ): PenaltyResponse.Suspension

    @Operation(summary = "이용 정지 해제 (관리자)")
    @ApiResponse(responseCode = "200", description = "해제됨")
    @ApiResponse(responseCode = "404", description = "MEMBER_NOT_FOUND")
    fun lift(memberId: Long): PenaltyResponse.Suspension
}
