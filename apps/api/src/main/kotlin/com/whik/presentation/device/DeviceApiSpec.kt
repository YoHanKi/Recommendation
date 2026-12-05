package com.whik.presentation.device

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import org.springdoc.core.annotations.ParameterObject

/** 기기 API 문서. 구현은 [DeviceController] */
@Tag(name = "기기", description = "기기 등록(관리자), 주변 기기 조회(이용자), 위치·배터리 보고(기기)")
interface DeviceApiSpec {
    @Operation(summary = "기기 등록", description = "관리자가 기기를 등록한다. 배터리가 20% 미만이면 LOW_BATTERY로 등록된다.")
    @ApiResponse(responseCode = "201", description = "등록됨")
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST: 형식 오류")
    @ApiResponse(responseCode = "409", description = "DEVICE_ALREADY_REGISTERED: 같은 시리얼 번호가 있다")
    fun register(request: DeviceRequest.Register): DeviceResponse.Detail

    @Operation(summary = "주변 기기 조회", description = "반경 안의 대여 가능 기기를 가까운 순으로 최대 50대 돌려준다. 반경은 1~2,000m, 기본 500m.")
    @ApiResponse(responseCode = "200", description = "조회됨 (없으면 빈 목록)")
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST: 좌표·반경 범위 밖")
    fun nearby(
        @ParameterObject request: DeviceRequest.Nearby,
    ): List<DeviceResponse.Nearby>

    @Operation(
        summary = "위치·배터리 보고",
        description = "기기가 측정한 위치와 배터리를 보고한다. 마지막 보고보다 이른 보고(늦게 도착한 보고)는 기기 상태에 반영하지 않고 원본만 저장한다.",
    )
    @ApiResponse(responseCode = "204", description = "받음")
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST: 형식 오류")
    @ApiResponse(responseCode = "404", description = "DEVICE_NOT_FOUND")
    fun report(
        deviceId: Long,
        request: DeviceRequest.ReportLocation,
    )
}
