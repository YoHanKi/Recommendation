package com.whik

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import java.time.Instant

/** 애플리케이션의 Clock 대신 테스트 시계를 쓴다. */
@TestConfiguration(proxyBeanMethods = false)
class TestClockConfiguration {
    @Bean
    @Primary
    fun testClock(): MutableClock = MutableClock(DEFAULT_NOW)

    companion object {
        /** 2026-12-05 12:00 KST (야간 할증 시간 밖) */
        val DEFAULT_NOW: Instant = Instant.parse("2026-12-05T03:00:00Z")
    }
}
