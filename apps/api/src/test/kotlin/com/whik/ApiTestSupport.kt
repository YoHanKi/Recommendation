package com.whik

import com.jayway.jsonpath.JsonPath
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.post
import org.testcontainers.junit.jupiter.Testcontainers

/**
 * API 통합 테스트 공통 설정: 실제 PostgreSQL(Testcontainers) + MockMvc.
 * 테스트마다 데이터를 비운다. Flyway 이력과 마이그레이션이 넣은 기준 데이터(요금 정책)는 남긴다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
@Testcontainers(disabledWithoutDocker = true)
abstract class ApiTestSupport {
    @Autowired
    lateinit var mockMvc: MockMvc

    @Autowired
    lateinit var jdbc: JdbcTemplate

    @BeforeEach
    fun cleanDatabase() {
        val tables =
            jdbc.queryForList(
                "select tablename from pg_tables where schemaname = 'public' and tablename not in (${KEEP_TABLES.joinToString { "'$it'" }})",
                String::class.java,
            )
        if (tables.isNotEmpty()) jdbc.execute("truncate table ${tables.joinToString()} restart identity cascade")
    }

    fun postJson(
        url: String,
        body: String,
        memberId: Long? = null,
    ): ResultActionsDsl =
        mockMvc.post(url) {
            contentType = MediaType.APPLICATION_JSON
            content = body
            memberId?.let { header("X-Member-Id", it) }
        }

    /** 가입하고 회원 ID를 돌려준다. */
    fun join(
        name: String = "홍길동",
        birth: String = "19950101",
        phone: String = "01012345678",
    ): Long {
        val body =
            postJson(
                "/members",
                """{"identityToken":"fake:$name:$birth:$phone","agreedTerms":["SERVICE","PRIVACY_COLLECTION","LOCATION_BASED_SERVICE"]}""",
            ).andReturn().response.contentAsString
        return JsonPath.parse(body).read("$.memberId", Long::class.java)
    }

    companion object {
        private val KEEP_TABLES = listOf("flyway_schema_history", "fare_policies")
    }
}
