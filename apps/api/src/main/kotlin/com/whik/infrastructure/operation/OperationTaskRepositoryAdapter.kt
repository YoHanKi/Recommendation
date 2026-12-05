package com.whik.infrastructure.operation

import com.whik.domain.operation.OperationTask
import com.whik.domain.operation.OperationTaskRepository
import com.whik.domain.operation.TaskStatus
import com.whik.domain.operation.TaskType
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Repository

@Repository
class OperationTaskRepositoryAdapter(
    private val jpa: OperationTaskJpaRepository,
) : OperationTaskRepository {
    override fun save(task: OperationTask): OperationTask = jpa.save(task)

    override fun findById(id: Long): OperationTask? = jpa.findById(id).orElse(null)

    override fun findOpenTypes(deviceId: Long): Set<TaskType> = jpa.findTypesByDeviceIdAndStatusIn(deviceId, TaskStatus.OPEN_STATUSES).toSet()

    override fun findOpen(limit: Int): List<OperationTask> =
        jpa.findByStatusInOrderByPriorityAscCreatedAtAsc(TaskStatus.OPEN_STATUSES, PageRequest.of(0, limit))
}
