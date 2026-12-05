package com.whik.presentation.zone

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag

/** 운행 금지 구역 위반 기록 API 문서. 구현은 [ZoneViolationController] */
@Tag(name = "지오펜스")
interface ZoneViolationApiSpec {
    @Operation(
        summary = "대여의 운행 금지 구역 위반 기록 (관리자)",
        description = "들어간 시각, 나온 시각, 30초 넘게 머물러 감속시켰는지. 패널티(NO_RIDING_ZONE)를 줄 때 근거로 본다.",
    )
    @ApiResponse(responseCode = "200", description = "조회됨 (없으면 빈 목록)")
    fun violations(rentalId: Long): List<ZoneResponse.Violation>
}
