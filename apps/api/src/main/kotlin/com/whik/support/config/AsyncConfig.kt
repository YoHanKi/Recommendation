package com.whik.support.config

import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableAsync

/** @Async는 Spring Boot가 만든 applicationTaskExecutor 스레드 풀에서 돈다 (설정: spring.task.execution.*) */
@Configuration
@EnableAsync
class AsyncConfig
