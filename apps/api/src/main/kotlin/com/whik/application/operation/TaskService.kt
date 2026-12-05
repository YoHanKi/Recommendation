package com.whik.application.operation

import com.whik.domain.common.GeoPoint
import com.whik.domain.device.DeviceRepository
import com.whik.domain.operation.OperationTask
import com.whik.domain.operation.OperationTaskRepository
import com.whik.domain.operation.TaskCompletion
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/** 운영자 작업: 목록, 배정, 완료 */
@Service
class TaskService(
    private val taskRepository: OperationTaskRepository,
    private val deviceRepository: DeviceRepository,
    private val clock: Clock,
) {
    /** 열린 작업을 우선순위 순, 같은 순위는 운영자 위치에서 가까운 순으로 (기획서 7.3) */
    @Transactional(readOnly = true)
    fun openTasks(
        latitude: Double?,
        longitude: Double?,
    ): List<OperationResult.Task> {
        val from = if (latitude != null && longitude != null) GeoPoint(latitude, longitude) else null
        return taskRepository.findOpen(LIST_LIMIT)
            .sortedWith(compareBy<OperationTask> { it.priority }.thenBy { from?.let { p -> it.position.distanceMetersTo(p) } ?: 0.0 })
            .map { OperationResult.Task.of(it, from) }
    }

    @Transactional
    fun assign(
        taskId: Long,
        operatorId: Long,
    ): OperationResult.Task {
        val task = findTask(taskId)
        task.assign(operatorId, clock.instant())
        return OperationResult.Task.of(task, null)
    }

    @Transactional
    fun complete(
        taskId: Long,
        command: OperationCommand.CompleteTask,
    ): OperationResult.Task {
        val task = findTask(taskId)
        val device = deviceRepository.findById(task.deviceId) ?: throw WhikException(ErrorCode.DEVICE_NOT_FOUND)
        val relocatedTo = if (command.latitude != null && command.longitude != null) GeoPoint(command.latitude, command.longitude) else null
        TaskCompletion.complete(task, command.operatorId, device, relocatedTo, clock.instant())
        return OperationResult.Task.of(task, null)
    }

    private fun findTask(taskId: Long): OperationTask = taskRepository.findById(taskId) ?: throw WhikException(ErrorCode.TASK_NOT_FOUND)

    companion object {
        const val LIST_LIMIT = 500
    }
}
