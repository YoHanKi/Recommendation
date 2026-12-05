package com.whik.presentation.device

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag

/** 기기 명령 API 문서. 구현은 [DeviceCommandController]. 호출자는 기기(시뮬레이터)다 */
@Tag(name = "기기 명령", description = "기기가 서버 명령(잠금 해제·잠금·속도 제한)을 폴링으로 가져가고 결과를 응답한다")
interface DeviceCommandApiSpec {
    @Operation(
        summary = "실행할 명령 가져가기",
        description = "끝나지 않았고 시간이 남은 명령을 오래된 순으로 돌려준다. 가져간 명령도 응답 전이면 다음에 다시 내려 준다 (기기 재시작 대비). " +
            "응답 시간: 잠금 해제 15초, 잠금·속도 제한 60초.",
    )
    @ApiResponse(responseCode = "200", description = "명령 목록 (없으면 빈 목록)")
    @ApiResponse(responseCode = "404", description = "DEVICE_NOT_FOUND")
    fun commands(deviceId: Long): List<DeviceResponse.Command>

    @Operation(
        summary = "명령 결과 응답",
        description = "잠금 해제 성공이면 대여가 시작(과금 시작)되고, 실패면 대여가 요금 없이 취소된다. 잠금 실패면 기기가 점검 필요로 바뀐다. " +
            "같은 명령에 다시 응답하면 무시한다.",
    )
    @ApiResponse(responseCode = "204", description = "받음")
    @ApiResponse(responseCode = "404", description = "COMMAND_NOT_FOUND, DEVICE_NOT_FOUND")
    @ApiResponse(responseCode = "409", description = "COMMAND_EXPIRED: 응답 시간이 지났다. 잠금 해제였다면 기기는 다시 잠가야 한다")
    fun acknowledge(
        deviceId: Long,
        commandId: Long,
        request: DeviceRequest.Ack,
    )
}
