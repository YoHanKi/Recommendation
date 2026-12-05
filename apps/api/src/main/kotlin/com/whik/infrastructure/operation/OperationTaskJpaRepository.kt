package com.whik.infrastructure.operation

import com.whik.domain.operation.OperationTask
import com.whik.domain.operation.TaskStatus
import com.whik.domain.operation.TaskType
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface OperationTaskJpaRepository : JpaRepository<OperationTask, Long> {
    @Query("select t.type from OperationTask t where t.deviceId = :deviceId and t.status in :statuses")
    fun findTypesByDeviceIdAndStatusIn(
        deviceId: Long,
        statuses: Collection<TaskStatus>,
    ): List<TaskType>

    fun findByStatusInOrderByPriorityAscCreatedAtAsc(
        statuses: Collection<TaskStatus>,
        pageable: Pageable,
    ): List<OperationTask>
}
