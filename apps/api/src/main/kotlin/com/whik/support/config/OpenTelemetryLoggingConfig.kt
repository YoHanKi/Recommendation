package com.whik.support.config

import io.opentelemetry.api.OpenTelemetry
import io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender
import org.springframework.beans.factory.InitializingBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * logback-spring.xml의 OTEL 어펜더에 Spring이 만든 OpenTelemetry SDK를 연결한다.
 * 연결 전(기동 초반)에 찍힌 로그는 어펜더가 정해진 개수만큼 모아 두었다가 연결 뒤에 보낸다 (logback-spring.xml).
 * 로그는 수집기를 거쳐 Loki로 나가므로, 개인정보를 로그에 남기지 않는 규칙이 그대로 적용된다.
 */
@Configuration(proxyBeanMethods = false)
class OpenTelemetryLoggingConfig {
    @Bean
    fun openTelemetryAppenderInstaller(openTelemetry: OpenTelemetry): InitializingBean = InitializingBean { OpenTelemetryAppender.install(openTelemetry) }
}
