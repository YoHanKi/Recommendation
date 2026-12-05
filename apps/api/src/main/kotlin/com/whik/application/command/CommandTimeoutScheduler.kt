package com.whik.application.command

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** 응답 없는 명령 처리의 입구. 잠금 해제 응답 대기(15초)보다 짧은 주기로 돈다 */
@Component
@ConditionalOnProperty("whik.command.scheduling.enabled", havingValue = "true", matchIfMissing = true)
class CommandTimeoutScheduler(
    private val commandService: DeviceCommandService,
) {
    @Scheduled(fixedDelayString = "\${whik.command.scheduling.timeout-check-delay:5s}")
    fun expireOverdue() {
        commandService.expireOverdue()
    }
}
