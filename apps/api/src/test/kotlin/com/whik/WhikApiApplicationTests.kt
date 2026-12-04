package com.whik

import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer

// 실제 PostgreSQL 컨테이너로 애플리케이션 컨텍스트가 뜨는지 확인한다.
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class WhikApiApplicationTests {
    companion object {
        @Container
        @ServiceConnection
        @JvmStatic
        val postgres = PostgreSQLContainer("postgres:18")
    }

    @Test
    fun `컨텍스트가 뜬다`() {
    }
}
