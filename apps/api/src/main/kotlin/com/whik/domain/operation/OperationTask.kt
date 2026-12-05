package com.whik.domain.operation

import com.whik.domain.common.GeoPoint
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import jakarta.persistence.Column
import jakarta.persistence.Embedded
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 운영자가 현장에서 할 작업 하나. 위치는 만들 때의 기기 위치다 */
@Entity
@Table(name = "operation_tasks")
class OperationTask private constructor(
    deviceId: Long,
    type: TaskType,
    reason: TaskReason,
    position: GeoPoint,
    createdAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, updatable = false)
    var deviceId: Long = deviceId
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    var type: TaskType = type
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    var reason: TaskReason = reason
        protected set

    @Column(nullable = false, updatable = false)
    var priority: Int = type.priority
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: TaskStatus = TaskStatus.OPEN
        protected set

    @Embedded
    var position: GeoPoint = position
        protected set

    var assigneeId: Long? = null
        protected set

    @Column(nullable = false, updatable = false)
    var createdAt: Instant = createdAt
        protected set

    var assignedAt: Instant? = null
        protected set

    var completedAt: Instant? = null
        protected set

    /** 운영자에게 배정. 같은 운영자가 다시 배정받으면 그대로 둔다 */
    fun assign(
        operatorId: Long,
        at: Instant,
    ) {
        if (status == TaskStatus.ASSIGNED && assigneeId == operatorId) return
        if (status != TaskStatus.OPEN) throw WhikException(ErrorCode.TASK_NOT_ASSIGNABLE)
        status = TaskStatus.ASSIGNED
        assigneeId = operatorId
        assignedAt = at
    }

    /** 배정받은 운영자만 완료할 수 있다 */
    fun complete(
        operatorId: Long,
        at: Instant,
    ) {
        if (status != TaskStatus.ASSIGNED || assigneeId != operatorId) throw WhikException(ErrorCode.TASK_NOT_ASSIGNED_TO_OPERATOR)
        status = TaskStatus.DONE
        completedAt = at
    }

    companion object {
        fun create(
            deviceId: Long,
            type: TaskType,
            reason: TaskReason,
            position: GeoPoint,
            at: Instant,
        ): OperationTask = OperationTask(deviceId, type, reason, position, at)
    }
}
