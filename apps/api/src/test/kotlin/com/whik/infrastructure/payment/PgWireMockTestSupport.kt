package com.whik.infrastructure.payment

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import com.whik.TestcontainersConfiguration
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.junit.jupiter.Testcontainers

/**
 * PG 응답을 WireMock으로 흉내 내는 통합 테스트의 공통 설정.
 * 서킷 브레이커는 빨리 열리도록 창을 4건으로 줄이고, 응답 대기는 1초로 줄인다.
 */
@SpringBootTest(
    properties = [
        "whik.pg.toss.secret-key=test_sk_dummy",
        "whik.pg.easypay.mall-id=T0000001",
        "whik.pg.easypay.secret-key=easypay-test-secret",
        "spring.cloud.openfeign.client.config.toss-payments.read-timeout=1000",
        "spring.cloud.openfeign.client.config.easypay.read-timeout=1000",
        "resilience4j.circuitbreaker.instances.toss-payments.sliding-window-size=4",
        "resilience4j.circuitbreaker.instances.toss-payments.minimum-number-of-calls=4",
        "resilience4j.circuitbreaker.instances.easypay.sliding-window-size=4",
        "resilience4j.circuitbreaker.instances.easypay.minimum-number-of-calls=4",
    ],
)
@Import(TestcontainersConfiguration::class)
@Testcontainers(disabledWithoutDocker = true)
abstract class PgWireMockTestSupport {
    @Autowired
    lateinit var circuitBreakerRegistry: CircuitBreakerRegistry

    @BeforeEach
    fun resetPgState() {
        wireMock.resetAll()
        circuitBreakerRegistry.allCircuitBreakers.forEach { it.reset() }
    }

    companion object {
        @JvmStatic
        val wireMock: WireMockServer = WireMockServer(options().dynamicPort()).apply { start() }

        @JvmStatic
        @DynamicPropertySource
        fun pgBaseUrls(registry: DynamicPropertyRegistry) {
            registry.add("whik.pg.toss.base-url") { wireMock.baseUrl() }
            registry.add("whik.pg.easypay.base-url") { wireMock.baseUrl() }
        }
    }
}
