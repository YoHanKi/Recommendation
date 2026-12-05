package com.whik.presentation.member

import com.whik.ApiTestSupport
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class LicenseApiTest : ApiTestSupport() {
    @Test
    fun `면허를 등록하면 진위 확인 결과와 마스킹한 번호를 돌려주고 번호는 암호화해 저장한다`() {
        val memberId = join()

        postJson("/api/v1/members/me/license", """{"licenseNumber":"11-23-123456-78","uniqueIdConsent":true}""", memberId).andExpect {
            status { isOk() }
            jsonPath("$.status") { value("VERIFIED") }
            jsonPath("$.maskedLicenseNumber") { value("**-**-******-78") }
        }

        val stored = jdbc.queryForObject("select license_number from driver_licenses where member_id = ?", String::class.java, memberId)
        assertThat(stored).startsWith("v2:").doesNotContain("112312345678")
        val consents =
            jdbc.queryForObject(
                "select count(*) from terms_agreements where member_id = ? and terms_type = 'UNIQUE_ID_PROCESSING'",
                Int::class.java,
                memberId,
            )
        assertThat(consents).isEqualTo(1)
    }

    @Test
    fun `고유식별정보 처리에 동의하지 않으면 면허번호를 받지 않는다`() {
        val memberId = join()

        postJson("/api/v1/members/me/license", """{"licenseNumber":"11-23-123456-78","uniqueIdConsent":false}""", memberId).andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("UNIQUE_ID_CONSENT_REQUIRED") }
        }
        assertThat(jdbc.queryForObject("select count(*) from driver_licenses", Int::class.java)).isZero()
    }

    @Test
    fun `정지된 면허는 상태로 기록하고, 다시 등록하면 갱신한다`() {
        val memberId = join()

        postJson("/api/v1/members/me/license", """{"licenseNumber":"112312345699","uniqueIdConsent":true}""", memberId)
            .andExpect { jsonPath("$.status") { value("SUSPENDED_OR_REVOKED") } }
        postJson("/api/v1/members/me/license", """{"licenseNumber":"112312345678","uniqueIdConsent":true}""", memberId)
            .andExpect { jsonPath("$.status") { value("VERIFIED") } }

        assertThat(jdbc.queryForObject("select count(*) from driver_licenses", Int::class.java)).isEqualTo(1)
    }

    @Test
    fun `면허번호 형식이 틀리면 400`() {
        val memberId = join()

        postJson("/api/v1/members/me/license", """{"licenseNumber":"1234","uniqueIdConsent":true}""", memberId)
            .andExpect { status { isBadRequest() } }
    }
}
