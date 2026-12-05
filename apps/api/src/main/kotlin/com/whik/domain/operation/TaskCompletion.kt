package com.whik.domain.operation

import com.whik.domain.common.GeoPoint
import com.whik.domain.device.Device
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import java.time.Instant

/**
 * 작업 완료를 기기에 반영한다 (작업·기기 두 도메인).
 * - 배터리 교체: 배터리 100%
 * - 점검·수리: 다시 대여 가능
 * - 재배치: 운영자가 옮긴 위치 (필수)
 */
object TaskCompletion {
    const val SWAPPED_BATTERY_LEVEL = 100

    fun complete(
        task: OperationTask,
        operatorId: Long,
        device: Device,
        relocatedTo: GeoPoint?,
        at: Instant,
    ) {
        if (task.type == TaskType.REBALANCE && relocatedTo == null) throw WhikException(ErrorCode.RELOCATION_POSITION_REQUIRED)
        task.complete(operatorId, at)
        when (task.type) {
            TaskType.BATTERY_SWAP -> device.swapBattery(SWAPPED_BATTERY_LEVEL)
            TaskType.INSPECTION, TaskType.REPAIR -> device.restoreToService()
            TaskType.REBALANCE -> device.relocate(checkNotNull(relocatedTo), at)
        }
    }
}
