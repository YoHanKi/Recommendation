package com.whik.presentation.penalty

import com.whik.ApiTestSupport
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import java.time.Duration

class PenaltyApiTest : ApiTestSupport() {
    @Test
    fun `90일 안에 위반이 3회면 30일 정지되고, 기간이 지나면 다시 빌릴 수 있다`() {
        val memberId = readyMember()
        val rentalId = rent(memberId, registerDevice("WHIK-0001"))
        returnDevice(memberId, rentalId)
        settle(rentalId)

        issue(rentalId, "PARKING_VIOLATION").andExpect { jsonPath("$.suspendedUntil") { doesNotExist() } }
        issue(rentalId, "PARKING_VIOLATION")
        issue(rentalId, "TOWED", fee = 40000).andExpect {
            status { isCreated() }
            jsonPath("$.penalty.feeStatus") { value("UNBILLED") }
            jsonPath("$.suspendedUntil") { value("2027-01-04T03:00:00Z") } // 12-05 + 30일
        }

        postJson("/api/v1/rentals", """{"deviceId":${registerDevice("WHIK-0002")}}""", memberId)
            .andExpect { jsonPath("$.code") { value("MEMBER_SUSPENDED") } }

        clock.advance(Duration.ofDays(30))
        mockMvc.get("/api/v1/members/me") { header("X-Member-Id", memberId) }.andExpect { jsonPath("$.status") { value("ACTIVE") } }
        assertThat(rent(memberId, registerDevice("WHIK-0003"))).isPositive()
    }

    @Test
    fun `90일보다 오래된 위반은 세지 않는다`() {
        val memberId = readyMember()
        val rentalId = rent(memberId, registerDevice())
        returnDevice(memberId, rentalId)
        settle(rentalId)

        issue(rentalId, "PARKING_VIOLATION")
        issue(rentalId, "PARKING_VIOLATION")
        clock.advance(Duration.ofDays(91))

        issue(rentalId, "PARKING_VIOLATION").andExpect { jsonPath("$.suspendedUntil") { doesNotExist() } }
        mockMvc.get("/api/v1/members/me/penalties") { header("X-Member-Id", memberId) }.andExpect { jsonPath("$.length()") { value(3) } }
    }

    @Test
    fun `관리자는 수동으로 정지·해제할 수 있다`() {
        val memberId = readyMember()

        postJson("/api/v1/members/$memberId/suspension", """{"days":7}""").andExpect {
            jsonPath("$.status") { value("SUSPENDED") }
            jsonPath("$.suspendedUntil") { value("2026-12-12T03:00:00Z") }
        }
        postJson("/api/v1/rentals", """{"deviceId":${registerDevice()}}""", memberId).andExpect { jsonPath("$.code") { value("MEMBER_SUSPENDED") } }

        mockMvc.delete("/api/v1/members/$memberId/suspension").andExpect { jsonPath("$.status") { value("ACTIVE") } }
        assertThat(rent(memberId, registerDevice("WHIK-0002"))).isPositive()
    }

    private fun issue(
        rentalId: Long,
        type: String,
        fee: Long = 0,
    ) = postJson("/api/v1/penalties", """{"rentalId":$rentalId,"type":"$type","feeAmount":$fee}""")

    /** 결제 결과와 무관하게 다음 대여를 할 수 있게 */
    private fun settle(rentalId: Long) {
        await()
        jdbc.update("update rentals set status = 'PAID' where id = ?", rentalId)
    }

    private fun await() {
        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(10)).until { taskExecutor.activeCount == 0 }
    }
}
