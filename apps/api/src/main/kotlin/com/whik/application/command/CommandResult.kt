package com.whik.application.command

import com.whik.domain.command.DeviceCommand

/** 기기 명령 유스케이스 출력 */
class CommandResult private constructor() {
    /** @property speedLimitKmh SET_SPEED_LIMIT의 제한 속도. null이면 제한 해제 */
    data class Command(
        val commandId: Long,
        val type: String,
        val speedLimitKmh: Int?,
    ) {
        companion object {
            fun from(command: DeviceCommand): Command = Command(command.id, command.type.name, command.speedLimitKmh)
        }
    }
}
