package com.whik.domain.operation

interface OperationTaskRepository {
    fun save(task: OperationTask): OperationTask

    fun findById(id: Long): OperationTask?

    /** 기기의 열린(OPEN·ASSIGNED) 작업 종류 */
    fun findOpenTypes(deviceId: Long): Set<TaskType>

    /** 열린 작업, 우선순위 순으로 최대 [limit]개 */
    fun findOpen(limit: Int): List<OperationTask>
}
