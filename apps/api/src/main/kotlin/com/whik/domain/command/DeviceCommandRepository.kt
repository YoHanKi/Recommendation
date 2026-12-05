package com.whik.domain.command

import java.time.Instant

interface DeviceCommandRepository {
    fun save(command: DeviceCommand): DeviceCommand

    fun findByIdAndDeviceId(
        id: Long,
        deviceId: Long,
    ): DeviceCommand?

    fun findById(id: Long): DeviceCommand?

    /** 기기가 가져갈 명령: 끝나지 않았고 시간이 남은 것, 오래된 순 */
    fun findDeliverable(
        deviceId: Long,
        at: Instant,
    ): List<DeviceCommand>

    /** 끝나지 않았는데 시간이 지난 명령 ID */
    fun findOverdueIds(
        at: Instant,
        limit: Int,
    ): List<Long>
}
