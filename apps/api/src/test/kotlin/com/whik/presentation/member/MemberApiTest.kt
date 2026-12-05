package com.whik.presentation.member

import com.whik.ApiTestSupport
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.get

class MemberApiTest : ApiTestSupport() {
    @Test
    fun `가입하면 마스킹한 이름과 휴대폰 번호만 응답한다`() {
        postJson(
            "/api/v1/members",
            """{"identityToken":"fake:홍길동:19950101:010-1234-5678","agreedTerms":["SERVICE","PRIVACY_COLLECTION","LOCATION_BASED_SERVICE"]}""",
        ).andExpect {
            status { isCreated() }
            jsonPath("$.maskedName") { value("홍*동") }
            jsonPath("$.maskedPhone") { value("010-****-5678") }
            jsonPath("$.status") { value("ACTIVE") }
        }
    }

    @Test
    fun `개인정보는 DB에 평문으로 남지 않고 다시 읽으면 복호화된다`() {
        val memberId = join(name = "홍길동", phone = "01012345678")

        val row = jdbc.queryForMap("select ci, name, birth_date, phone from identity_verifications where member_id = ?", memberId)
        assertThat(row.values.map { it.toString() })
            .allSatisfy { assertThat(it).startsWith("v2:") }
            .noneMatch { it.contains("홍길동") || it.contains("01012345678") || it.contains("1995") }

        mockMvc.get("/api/v1/members/me") { header("X-Member-Id", memberId) }.andExpect {
            status { isOk() }
            jsonPath("$.maskedName") { value("홍*동") }
        }
    }

    @Test
    fun `같은 사람(CI)은 두 번 가입할 수 없다`() {
        join()

        postJson(
            "/api/v1/members",
            """{"identityToken":"fake:홍길동:19950101:01012345678","agreedTerms":["SERVICE","PRIVACY_COLLECTION","LOCATION_BASED_SERVICE"]}""",
        ).andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("ALREADY_JOINED") }
        }
    }

    @Test
    fun `필수 약관에 동의하지 않으면 가입할 수 없다`() {
        postJson("/api/v1/members", """{"identityToken":"fake:홍길동:19950101:01012345678","agreedTerms":["SERVICE"]}""")
            .andExpect { jsonPath("$.code") { value("REQUIRED_TERMS_NOT_AGREED") } }
    }

    @Test
    fun `만 16세 미만은 가입할 수 없다`() {
        postJson(
            "/api/v1/members",
            """{"identityToken":"fake:김어린:20200101:01099998888","agreedTerms":["SERVICE","PRIVACY_COLLECTION","LOCATION_BASED_SERVICE"]}""",
        ).andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("UNDER_AGE") }
        }
    }

    @Test
    fun `본인인증 토큰이 잘못되면 거절하고 오류 응답에 입력값을 담지 않는다`() {
        postJson("/api/v1/members", """{"identityToken":"forged-token-01012345678","agreedTerms":["SERVICE"]}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("IDENTITY_VERIFICATION_FAILED") }
            content { string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("01012345678"))) }
        }
    }

    @Test
    fun `회원 ID 헤더가 없으면 401`() {
        mockMvc.get("/api/v1/members/me").andExpect { status { isUnauthorized() } }
    }
}
