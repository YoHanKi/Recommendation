package com.whik.domain.operation

import com.whik.domain.device.Device
import com.whik.domain.device.DeviceStatus
import java.time.Duration
import java.time.Instant

/**
 * 기기 상태로 만들 운영 작업을 정한다 (기획서 5.6). 같은 종류의 열린 작업이 있으면 만들지 않는다.
 * 열린 작업 확인과 생성 사이에 다른 곳이 같은 작업을 만들면 중복된다 (알려진 한계, P6에서 재현 후 비교).
 */
object TaskGenerationPolicy {
    val NO_SIGNAL_AFTER: Duration = Duration.ofMinutes(30)
    val IDLE_AFTER: Duration = Duration.ofHours(48)

    fun tasksFor(
        device: Device,
        openTypes: Set<TaskType>,
        now: Instant,
    ): List<OperationTask> {
        val wanted = mutableMapOf<TaskType, TaskReason>()
        val lastSeen = device.lastReportedAt ?: device.registeredAt
        if (device.status == DeviceStatus.MAINTENANCE && TaskType.REPAIR !in openTypes) wanted[TaskType.INSPECTION] = TaskReason.OUT_OF_SERVICE
        if (!lastSeen.isAfter(now.minus(NO_SIGNAL_AFTER))) wanted.putIfAbsent(TaskType.INSPECTION, TaskReason.NO_SIGNAL)
        if (device.status == DeviceStatus.LOW_BATTERY) wanted[TaskType.BATTERY_SWAP] = TaskReason.LOW_BATTERY
        if (device.status == DeviceStatus.AVAILABLE && !device.idleSince.isAfter(now.minus(IDLE_AFTER))) wanted[TaskType.REBALANCE] = TaskReason.IDLE
        return wanted
            .filterKeys { it !in openTypes }
            .map { (type, reason) -> OperationTask.create(device.id, type, reason, device.position, now) }
    }
}
