package com.whik.application.operation

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** 운영 작업 규칙 검사의 입구 */
@Component
@ConditionalOnProperty("whik.operation.scheduling.enabled", havingValue = "true", matchIfMissing = true)
class TaskGenerationScheduler(
    private val taskGenerationService: TaskGenerationService,
) {
    @Scheduled(fixedDelayString = "\${whik.operation.scheduling.generate-delay:60s}")
    fun generate() {
        taskGenerationService.generate()
    }
}
