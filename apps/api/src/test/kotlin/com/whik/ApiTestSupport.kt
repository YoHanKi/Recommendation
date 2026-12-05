package com.whik

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.okJson
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import com.jayway.jsonpath.JsonPath
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import java.time.Duration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.testcontainers.junit.jupiter.Testcontainers

/**
 * API 통합 테스트 공통 설정: 실제 PostgreSQL(Testcontainers) + MockMvc + 가짜 PG 서버(WireMock).
 * 테스트마다 데이터와 PG 응답 설정을 비운다. Flyway 이력과 마이그레이션이 넣은 기준 데이터(요금 정책)는 남긴다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class, TestClockConfiguration::class)
@Testcontainers(disabledWithoutDocker = true)
abstract class ApiTestSupport {
    @Autowired
    lateinit var mockMvc: MockMvc

    @Autowired
    lateinit var clock: MutableClock

    @Autowired
    lateinit var jdbc: JdbcTemplate

    @Autowired
    lateinit var circuitBreakerRegistry: CircuitBreakerRegistry

    @Autowired
    @Qualifier("applicationTaskExecutor")
    lateinit var taskExecutor: ThreadPoolTaskExecutor

    @BeforeEach
    fun resetState() {
        // 앞 테스트의 반납이 시작한 비동기 결제가 끝나기 전에 TRUNCATE하면 교착이 난다. 비동기 작업이 끝날 때까지 기다린다.
        await atMost Duration.ofSeconds(30) until { taskExecutor.activeCount == 0 && taskExecutor.threadPoolExecutor.queue.isEmpty() }
        val tables =
            jdbc.queryForList(
                "select tablename from pg_tables where schemaname = 'public' and tablename not in (${KEEP_TABLES.joinToString { "'$it'" }})",
                String::class.java,
            )
        if (tables.isNotEmpty()) jdbc.execute("truncate table ${tables.joinToString()} restart identity cascade")
        wireMock.resetAll()
        circuitBreakerRegistry.allCircuitBreakers.forEach { it.reset() }
        clock.set(TestClockConfiguration.DEFAULT_NOW)
        // 반납은 운영 구역 안에서만 된다. 테스트 좌표(서울)를 덮는 운영 구역을 기본으로 둔다
        registerZone("서울 운영 구역", "OPERATION_AREA", SEOUL_SERVICE_AREA)
    }

    /** 구역을 등록하고 ID를 돌려준다. [vertices]는 (위도, 경도) 목록 */
    fun registerZone(
        name: String,
        type: String,
        vertices: List<Pair<Double, Double>>,
        speedLimitKmh: Int? = null,
    ): Long {
        val points = vertices.joinToString { (lat, lng) -> """{"latitude":$lat,"longitude":$lng}""" }
        return postJson(
            "/api/v1/zones",
            """{"name":"$name","type":"$type","vertices":[$points],"speedLimitKmh":${speedLimitKmh ?: "null"}}""",
        ).read("$.zoneId").toLong()
    }

    fun postJson(
        url: String,
        body: String = "{}",
        memberId: Long? = null,
    ): ResultActionsDsl =
        mockMvc.post(url) {
            contentType = MediaType.APPLICATION_JSON
            content = body
            memberId?.let { header("X-Member-Id", it) }
        }

    fun ResultActionsDsl.read(path: String): String = JsonPath.parse(andReturn().response.contentAsString).read<Any>(path).toString()

    /** 가입하고 회원 ID를 돌려준다. */
    fun join(
        name: String = "홍길동",
        birth: String = "19950101",
        phone: String = "01012345678",
    ): Long =
        postJson(
            "/api/v1/members",
            """{"identityToken":"fake:$name:$birth:$phone","agreedTerms":["SERVICE","PRIVACY_COLLECTION","LOCATION_BASED_SERVICE"]}""",
        ).read("$.memberId").toLong()

    fun registerLicense(
        memberId: Long,
        licenseNumber: String = "112312345678",
    ) {
        postJson("/api/v1/members/me/license", """{"licenseNumber":"$licenseNumber","uniqueIdConsent":true}""", memberId)
    }

    /** 토스로 카드를 등록하고 카드 ID를 돌려준다. */
    fun registerCard(
        memberId: Long,
        billingKey: String = "bk_test_$memberId",
    ): Long {
        wireMock.stubFor(
            post(urlPathEqualTo("/v1/billing/authorizations/issue")).willReturn(
                okJson("""{"billingKey":"$billingKey","customerKey":"ck","cardCompany":"신한","cardNumber":"433012******1234"}"""),
            ),
        )
        val registrationId = postJson("/api/v1/members/me/payment-methods/registrations", memberId = memberId).read("$.registrationId")
        return postJson("/api/v1/members/me/payment-methods", """{"registrationId":$registrationId,"authToken":"auth-key"}""", memberId)
            .read("$.paymentMethodId")
            .toLong()
    }

    fun registerDevice(
        serialNumber: String = "WHIK-0001",
        latitude: Double = 37.5665,
        longitude: Double = 126.9780,
        batteryLevel: Int = 80,
    ): Long =
        postJson(
            "/api/v1/devices",
            """{"serialNumber":"$serialNumber","latitude":$latitude,"longitude":$longitude,"batteryLevel":$batteryLevel}""",
        ).read("$.deviceId").toLong()

    /** 대여하고 대여 ID를 돌려준다. */
    /** 대여하고, 기기가 잠금 해제 명령을 가져가 성공 응답한 것까지 흉내 낸다 (대여 ACTIVE). 대여 ID를 돌려준다 */
    fun rent(
        memberId: Long,
        deviceId: Long,
        couponId: Long? = null,
    ): Long {
        val rentalId =
            postJson("/api/v1/rentals", """{"deviceId":$deviceId,"couponId":${couponId ?: "null"}}""", memberId).read("$.rentalId").toLong()
        answerCommands(deviceId, "UNLOCK", success = true)
        return rentalId
    }

    /** 기기가 명령을 가져가 [type] 명령에 응답한다. 응답한 명령 ID를 돌려준다 */
    fun answerCommands(
        deviceId: Long,
        type: String,
        success: Boolean,
    ): List<Long> {
        val body = mockMvc.get("/api/v1/devices/$deviceId/commands").andReturn().response.contentAsString
        val ids = JsonPath.parse(body).read<List<Any>>("$[?(@.type == '$type')].commandId").map { it.toString().toLong() }
        ids.forEach { postJson("/api/v1/devices/$deviceId/commands/$it/ack", """{"success":$success}""").andExpect { status { isNoContent() } } }
        return ids
    }

    fun returnDevice(
        memberId: Long,
        rentalId: Long,
        latitude: Double = 37.5670,
        longitude: Double = 126.9790,
    ): ResultActionsDsl = postJson("/api/v1/rentals/$rentalId/return", """{"latitude":$latitude,"longitude":$longitude}""", memberId)

    /** 대여 자격을 모두 갖춘 회원 (가입 + 면허 + 카드) */
    fun readyMember(
        name: String = "홍길동",
        phone: String = "01012345678",
    ): Long = join(name = name, phone = phone).also { registerLicense(it); registerCard(it) }

    companion object {
        private val KEEP_TABLES = listOf("flyway_schema_history", "fare_policies")

        /** 서울을 덮는 사각형 (위도 37.40~37.70, 경도 126.80~127.20) */
        val SEOUL_SERVICE_AREA = listOf(37.40 to 126.80, 37.40 to 127.20, 37.70 to 127.20, 37.70 to 126.80)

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
