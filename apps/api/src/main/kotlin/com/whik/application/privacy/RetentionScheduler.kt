package com.whik.application.privacy

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** 보존 기한 파기의 입구. 매일 새벽 (서비스 시간대) */
@Component
@ConditionalOnProperty("whik.privacy.scheduling.enabled", havingValue = "true", matchIfMissing = true)
class RetentionScheduler(
    private val retentionService: RetentionService,
) {
    @Scheduled(cron = "\${whik.privacy.scheduling.purge-cron:0 30 3 * * *}", zone = "Asia/Seoul")
    fun purge() {
        retentionService.purgeExpired()
    }
}
