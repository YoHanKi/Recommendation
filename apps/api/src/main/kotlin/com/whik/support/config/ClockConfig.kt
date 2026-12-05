package com.whik.support.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/**
 * 현재 시각은 이 Clock에서만 얻는다 (Instant.now() 직접 호출 금지). 테스트는 고정 Clock으로 바꿔 끼운다.
 */
@Configuration
class ClockConfig {
    @Bean
    fun clock(): Clock = Clock.systemUTC()
}
