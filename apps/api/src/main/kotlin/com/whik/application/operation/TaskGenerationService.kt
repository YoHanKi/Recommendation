package com.whik.application.operation

import com.whik.domain.device.DeviceRepository
import com.whik.domain.operation.OperationTaskRepository
import com.whik.domain.operation.TaskGenerationPolicy
import com.whik.support.tx.TransactionRunner
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock

/**
 * 운영 작업 규칙 검사 (주기 배치, 사용자 결정). 규칙에 걸릴 수 있는 기기만 고르고, 기기마다 트랜잭션을 나눈다.
 * 작업이 최대 배치 주기만큼 늦게 생긴다. 지연이 문제가 되면 이벤트 방식과 비교한다 (P6).
 */
@Service
class TaskGenerationService(
    private val deviceRepository: DeviceRepository,
    private val taskRepository: OperationTaskRepository,
    private val tx: TransactionRunner,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** @return 만든 작업 수 */
    fun generate(): Int {
        val now = clock.instant()
        val deviceIds =
            tx.read {
                deviceRepository.findTaskCandidateIds(now.minus(TaskGenerationPolicy.NO_SIGNAL_AFTER), now.minus(TaskGenerationPolicy.IDLE_AFTER), BATCH_SIZE)
            }
        return deviceIds.sumOf { deviceId ->
            runCatching { tx.write { generateFor(deviceId) } }
                .onFailure { log.warn("운영 작업 생성 실패 deviceId={}", deviceId, it) }
                .getOrDefault(0)
        }
    }

    private fun generateFor(deviceId: Long): Int {
        val device = deviceRepository.findById(deviceId) ?: return 0
        val tasks = TaskGenerationPolicy.tasksFor(device, taskRepository.findOpenTypes(deviceId), clock.instant())
        tasks.forEach(taskRepository::save)
        return tasks.size
    }

    companion object {
        const val BATCH_SIZE = 1000
    }
}
