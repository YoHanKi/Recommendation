package com.whik.presentation.operation

import com.whik.application.operation.OperationResult
import java.time.Instant

/** 운영 API 응답 */
class OperationResponse private constructor() {
    /**
     * @property type REPAIR, INSPECTION, BATTERY_SWAP, REBALANCE
     * @property reason FAULT_REPORT, OUT_OF_SERVICE, NO_SIGNAL, LOW_BATTERY, IDLE
     * @property priority 작을수록 먼저 (안전 > 배터리 > 재배치)
     */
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
            fun from(r: OperationResult.Task): Task =
                Task(r.taskId, r.deviceId, r.type, r.reason, r.priority, r.status, r.latitude, r.longitude, r.assigneeId, r.createdAt, r.distanceMeters)
        }
    }

    data class FaultReport(
        val reportId: Long,
        val deviceId: Long,
        val taskCreated: Boolean,
    ) {
        companion object {
            fun from(r: OperationResult.FaultReport): FaultReport = FaultReport(r.reportId, r.deviceId, r.taskCreated)
        }
    }
}
