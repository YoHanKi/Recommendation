package com.whik.application.operation

import com.whik.domain.common.GeoPoint
import com.whik.domain.operation.OperationTask
import java.time.Instant
import kotlin.math.roundToInt

/** 운영 유스케이스 출력 */
class OperationResult private constructor() {
    /** @property distanceMeters 운영자 위치에서의 거리 (위치를 주지 않으면 null) */
    data class Task(
        val taskId: Long,
        val deviceId: Long,
        val type: String,
        val reason: String,
        val priority: Int,
        val status: String,
        val latitude: Double,
        val longitude: Double,
        val assigneeId: Long?,
        val createdAt: Instant,
        val distanceMeters: Int?,
    ) {
        companion object {
            fun of(
                task: OperationTask,
                from: GeoPoint?,
            ): Task =
                Task(
                    task.id, task.deviceId, task.type.name, task.reason.name, task.priority, task.status.name,
                    task.position.latitude, task.position.longitude, task.assigneeId, task.createdAt,
                    from?.let { task.position.distanceMetersTo(it).roundToInt() },
                )
        }
    }

    /** @property taskCreated 이 신고로 새 수리 작업이 생겼는가 (이미 열린 수리 작업이 있으면 false) */
    data class FaultReport(
        val reportId: Long,
        val deviceId: Long,
        val taskCreated: Boolean,
    )
}
