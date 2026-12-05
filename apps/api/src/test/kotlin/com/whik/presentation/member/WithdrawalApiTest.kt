package com.whik.presentation.member

import com.github.tomakehurst.wiremock.client.WireMock.okJson
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import com.whik.ApiTestSupport
import com.whik.application.privacy.RetentionService
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.untilAsserted
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import java.time.Duration

class WithdrawalApiTest : ApiTestSupport() {
    @Autowired
    lateinit var retentionService: RetentionService

    private val joinBody = """{"identityToken":"fake:홍길동:19950101:01012345678","agreedTerms":["SERVICE","PRIVACY_COLLECTION","LOCATION_BASED_SERVICE"]}"""

    @Test
    fun `탈퇴하면 본인인증·면허·카드 정보를 파기하고 동의를 철회하며, 재가입 제한용 인덱스만 남긴다`() {
        val memberId = readyMember()

        withdraw(memberId).andExpect { status { isNoContent() } }

        assertThat(count("identity_verifications")).isZero()
        assertThat(count("driver_licenses")).isZero()
        val card = jdbc.queryForMap("select status, billing_key, card_last4 from payment_methods where member_id = ?", memberId)
        assertThat(card["status"]).isEqualTo("DELETED")
        assertThat(card["billing_key"]).isNull()
        assertThat(card["card_last4"]).isNull()
        assertThat(jdbc.queryForObject("select count(*) from terms_agreements where member_id = ? and withdrawn_at is null", Int::class.java, memberId)).isZero()
        assertThat(jdbc.queryForObject("select status from members where id = ?", String::class.java, memberId)).isEqualTo("WITHDRAWN")
        val kept = jdbc.queryForObject("select ci_index from withdrawn_identities", String::class.java)!!
        assertThat(kept).hasSize(64).matches("[0-9a-f]+") // HMAC hex만, 원문 없음

        mockMvc.get("/api/v1/members/me") { header("X-Member-Id", memberId) }.andExpect { status { isNotFound() } }
        postJson("/api/v1/rentals", """{"deviceId":${registerDevice()}}""", memberId).andExpect { jsonPath("$.code") { value("MEMBER_NOT_ACTIVE") } }
        withdraw(memberId).andExpect { status { isNotFound() } }
    }

    @Test
    fun `이용 중이거나 결제가 끝나지 않은 대여가 있으면 탈퇴할 수 없고, 결제가 끝나면 탈퇴할 수 있다`() {
        wireMock.stubFor(post(urlPathMatching("/v1/billing/bk_[^/]+")).willReturn(okJson("""{"paymentKey":"pk_1","orderId":"o","status":"DONE","totalAmount":1150}""")))
        val memberId = readyMember()
        val rentalId = rent(memberId, registerDevice())

        withdraw(memberId).andExpect { jsonPath("$.code") { value("WITHDRAWAL_BLOCKED") } }

        returnDevice(memberId, rentalId)
        await atMost Duration.ofSeconds(10) untilAsserted {
            assertThat(jdbc.queryForObject("select status from rentals where id = ?", String::class.java, rentalId)).isEqualTo("PAID")
        }
        withdraw(memberId).andExpect { status { isNoContent() } }
    }

    @Test
    fun `탈퇴 후 30일 동안은 같은 사람이 다시 가입할 수 없고, 지나면 가입할 수 있다`() {
        withdraw(join())

        postJson("/api/v1/members", joinBody).andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("REJOIN_RESTRICTED") }
        }

        clock.advance(Duration.ofDays(30))
        assertThat(retentionService.purgeExpired().withdrawnIdentities).isEqualTo(1)
        postJson("/api/v1/members", joinBody).andExpect { status { isCreated() } }
    }

    @Test
    fun `6개월 지난 위치 보고 원본은 파기한다`() {
        val deviceId = registerDevice()
        report(deviceId, "2026-12-05T03:00:00Z")
        clock.advance(Duration.ofDays(100))
        report(deviceId, "2027-03-15T03:00:00Z")

        clock.advance(Duration.ofDays(81)) // 첫 보고는 181일, 두 번째는 81일 전

        assertThat(retentionService.purgeExpired().locationReports).isEqualTo(1)
        assertThat(count("location_reports")).isEqualTo(1)
    }

    private fun withdraw(memberId: Long): ResultActionsDsl = mockMvc.delete("/api/v1/members/me") { header("X-Member-Id", memberId) }

    private fun report(
        deviceId: Long,
        reportedAt: String,
    ) {
        postJson("/api/v1/devices/$deviceId/reports", """{"latitude":37.5665,"longitude":126.9780,"batteryLevel":80,"reportedAt":"$reportedAt"}""")
            .andExpect { status { isNoContent() } }
    }

    private fun count(table: String): Int = jdbc.queryForObject("select count(*) from $table", Int::class.java)!!
}
