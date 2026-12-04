package com.whik

import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.testcontainers.junit.jupiter.Testcontainers

// 실제 PostgreSQL 컨테이너로 애플리케이션 컨텍스트가 뜨는지 확인한다.
@SpringBootTest
@Import(TestcontainersConfiguration::class)
@Testcontainers(disabledWithoutDocker = true)
class WhikApiApplicationTests {
    @Test
    fun `컨텍스트가 뜬다`() {
    }
}
