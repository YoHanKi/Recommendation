package com.whik.presentation.operation

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag

/** 기기 고장 신고 API 문서. 구현은 [FaultReportController]. 대여 중 신고는 대여 API에 있다 */
@Tag(name = "고장 신고", description = "대여 중이 아닐 때 발견한 기기 고장 신고")
interface FaultReportApiSpec {
    @Operation(
        summary = "기기 고장 신고",
        description = "기기를 대여 중지하고 수리 작업을 만든다. 다른 사람이 타는 중이면 기기는 그대로 두고 신고와 작업만 남긴다. " +
            "같은 기기에 수리 작업이 이미 열려 있으면 신고만 남긴다 (taskCreated=false).",
    )
    @ApiResponse(responseCode = "201", description = "신고됨")
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    @ApiResponse(responseCode = "404", description = "DEVICE_NOT_FOUND")
    fun report(
        memberId: Long,
        deviceId: Long,
        request: OperationRequest.ReportFault,
    ): OperationResponse.FaultReport
}
