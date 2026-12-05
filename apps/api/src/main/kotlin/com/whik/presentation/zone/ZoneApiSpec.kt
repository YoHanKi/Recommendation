package com.whik.presentation.zone

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import org.springdoc.core.annotations.ParameterObject

/** 지오펜스 API 문서. 구현은 [ZoneController] */
@Tag(name = "지오펜스", description = "운영 구역·주차 금지·감속·운행 금지 구역 관리와 반납 가능 위치 확인")
interface ZoneApiSpec {
    @Operation(
        summary = "구역 등록 (관리자)",
        description = "꼭짓점을 차례로 보내 다각형 구역을 만든다 (구멍 없는 단순 다각형). 감속 구역(SLOW_DOWN)은 제한 속도가 필요하다.",
    )
    @ApiResponse(responseCode = "201", description = "등록됨")
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST: 형식 오류, 알 수 없는 종류, 꼭짓점 3개 미만, 감속 구역 제한 속도 없음")
    fun register(request: ZoneRequest.Register): ZoneResponse.Detail

    @Operation(summary = "구역 비활성화 (관리자)", description = "구역을 지우지 않고 비활성화한다. 비활성 구역은 판정과 조회에서 빠진다.")
    @ApiResponse(responseCode = "204", description = "비활성화됨")
    @ApiResponse(responseCode = "404", description = "ZONE_NOT_FOUND")
    fun deactivate(zoneId: Long)

    @Operation(summary = "지도 화면 안의 구역", description = "화면 범위와 겹치는 활성 구역을 돌려준다. 범위는 위도·경도 각각 0.5도까지, 최대 500개.")
    @ApiResponse(responseCode = "200", description = "조회됨")
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST: 최소가 최대보다 크거나 범위가 너무 넓다")
    fun findInViewport(
        @ParameterObject request: ZoneRequest.Viewport,
    ): List<ZoneResponse.Detail>

    @Operation(
        summary = "반납 가능 위치 확인",
        description = "반납 API와 같은 규칙으로 이 위치에서 반납할 수 있는지 미리 알려 준다. 운영 구역 안이고 주차 금지 구역 밖이어야 한다. 경계선 위는 구역 안으로 본다.",
    )
    @ApiResponse(responseCode = "200", description = "returnable과 불가 이유(OUTSIDE_SERVICE_AREA, IN_NO_PARKING_ZONE)")
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST")
    fun checkReturn(
        @ParameterObject request: ZoneRequest.ReturnCheck,
    ): ZoneResponse.ReturnCheck
}
