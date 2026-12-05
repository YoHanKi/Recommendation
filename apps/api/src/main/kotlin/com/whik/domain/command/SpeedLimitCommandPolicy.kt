package com.whik.domain.command

import com.whik.domain.device.Device
import java.time.Instant

/** 대여 중인 기기의 제한 속도가 바뀌어야 하면 명령을 만든다. 바뀌지 않았으면 null (보고마다 명령을 보내지 않는다) */
object SpeedLimitCommandPolicy {
    fun commandFor(
        device: Device,
        desiredKmh: Int?,
        at: Instant,
    ): DeviceCommand? {
        if (!device.isInUse() || !device.changeSpeedLimit(desiredKmh)) return null
        return DeviceCommand.speedLimit(device.id, desiredKmh, at)
    }
}
