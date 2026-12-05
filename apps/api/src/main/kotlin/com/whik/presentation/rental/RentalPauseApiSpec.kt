package com.whik.presentation.rental

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag

/** 일시정지 API 문서. 구현은 [RentalPauseController] */
@Tag(name = "대여")
interface RentalPauseApiSpec {
    @Operation(
        summary = "일시정지",
        description = "기기를 잠그고 대여는 이어 간다. 정지 시작 후 15분까지는 분당 요금의 50%, 그 뒤는 정상 요금(요금 정책 값). 정지 중에도 반납할 수 있다.",
    )
    @ApiResponse(responseCode = "200", description = "정지됨 (status PAUSED)")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    @ApiResponse(responseCode = "404", description = "RENTAL_NOT_FOUND")
    @ApiResponse(responseCode = "409", description = "RENTAL_NOT_ACTIVE: 타는 중이 아니다")
    fun pause(
        memberId: Long,
        rentalId: Long,
    ): RentalResponse.Detail

    @Operation(summary = "다시 타기", description = "잠금 해제 명령을 보내고 정상 요금으로 돌아간다. 잠금 해제가 실패하면 다시 정지·재개하거나 반납한다.")
    @ApiResponse(responseCode = "200", description = "재개됨 (status ACTIVE)")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    @ApiResponse(responseCode = "404", description = "RENTAL_NOT_FOUND")
    @ApiResponse(responseCode = "409", description = "RENTAL_NOT_PAUSED")
    fun resume(
        memberId: Long,
        rentalId: Long,
    ): RentalResponse.Detail
}
