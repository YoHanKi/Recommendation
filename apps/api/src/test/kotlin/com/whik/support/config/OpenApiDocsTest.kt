package com.whik.support.config

import com.jayway.jsonpath.JsonPath
import com.whik.ApiTestSupport
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.get

/** 생성된 OpenAPI 문서가 스펙 인터페이스와 공통 설정을 반영하는지 확인한다. */
class OpenApiDocsTest : ApiTestSupport() {
    private val docs by lazy { JsonPath.parse(mockMvc.get("/v3/api-docs").andReturn().response.contentAsString) }

    @Test
    fun `모든 API가 api v1 아래에 있다`() {
        val paths = docs.read<Map<String, Any>>("$.paths").keys

        assertThat(paths).isNotEmpty.allSatisfy { assertThat(it).startsWith("/api/v1/") }
        assertThat(paths).contains("/api/v1/members", "/api/v1/devices/nearby", "/api/v1/rentals/{rentalId}/return", "/api/v1/payments/{paymentId}/cancel")
    }

    @Test
    fun `회원 ID는 쿼리 파라미터가 아니라 X-Member-Id 헤더로 문서화된다`() {
        val params = docs.read<List<Map<String, Any>>>("$.paths['/api/v1/rentals'].post.parameters")

        assertThat(params.map { it["name"] to it["in"] }).containsExactly("X-Member-Id" to "header")
        assertThat(docs.read<Map<String, Any>>("$.paths['/api/v1/members'].post")).doesNotContainKey("parameters")
    }

    @Test
    fun `스펙 인터페이스의 설명과 오류 응답 형식이 문서에 들어간다`() {
        assertThat(docs.read<String>("$.paths['/api/v1/rentals'].post.summary")).isEqualTo("대여 시작")
        assertThat(docs.read<String>("$.paths['/api/v1/rentals'].post.responses['409'].content['application/json'].schema['\$ref']"))
            .isEqualTo("#/components/schemas/ErrorResponse")
    }

    @Test
    fun `주변 조회는 lat lng radius 쿼리 파라미터로 문서화된다`() {
        val names = docs.read<List<String>>("$.paths['/api/v1/devices/nearby'].get.parameters[*].name")

        assertThat(names).containsExactlyInAnyOrder("lat", "lng", "radius")
    }
}
