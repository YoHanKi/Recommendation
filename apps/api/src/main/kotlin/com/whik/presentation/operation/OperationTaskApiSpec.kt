package com.whik.presentation.operation

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import org.springdoc.core.annotations.ParameterObject

/** 운영 작업 API 문서. 구현은 [OperationTaskController]. 호출자는 운영자 앱이다 */
@Tag(name = "운영 작업", description = "규칙(배터리 부족·대여 중지·통신 끊김·장기 미대여)과 고장 신고로 생긴 현장 작업")
interface OperationTaskApiSpec {
    @Operation(
        summary = "열린 작업 목록",
        description = "OPEN·ASSIGNED 작업을 우선순위 순(수리 > 점검 > 배터리 교체 > 재배치), 같은 순위는 운영자 위치에서 가까운 순으로 최대 500개.",
    )
    @ApiResponse(responseCode = "200", description = "조회됨")
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST")
    fun openTasks(
        @ParameterObject request: OperationRequest.TaskQuery,
    ): List<OperationResponse.Task>

    @Operation(summary = "작업 맡기", description = "같은 운영자가 다시 맡으면 그대로 둔다.")
    @ApiResponse(responseCode = "200", description = "배정됨")
    @ApiResponse(responseCode = "404", description = "TASK_NOT_FOUND")
    @ApiResponse(responseCode = "409", description = "TASK_NOT_ASSIGNABLE: 다른 운영자가 맡았거나 끝난 작업")
    fun assign(
        taskId: Long,
        request: OperationRequest.Assign,
    ): OperationResponse.Task

    @Operation(
        summary = "작업 완료",
        description = "맡은 운영자만 완료할 수 있다. 배터리 교체는 배터리 100%, 점검·수리는 다시 대여 가능, 재배치는 옮긴 위치(필수)로 기기를 바꾼다.",
    )
    @ApiResponse(responseCode = "200", description = "완료됨")
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST, RELOCATION_POSITION_REQUIRED")
    @ApiResponse(responseCode = "404", description = "TASK_NOT_FOUND")
    @ApiResponse(responseCode = "409", description = "TASK_NOT_ASSIGNED_TO_OPERATOR")
    fun complete(
        taskId: Long,
        request: OperationRequest.Complete,
    ): OperationResponse.Task
}
