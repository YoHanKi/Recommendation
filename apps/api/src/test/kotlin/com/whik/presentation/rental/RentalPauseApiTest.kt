package com.whik.presentation.rental

import com.whik.ApiTestSupport
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

class RentalPauseApiTest : ApiTestSupport() {
    @Test
    fun `일시정지하면 잠그고, 다시 타면 열며, 정지 구간은 15분까지 절반 요금이다`() {
        val memberId = readyMember()
        val deviceId = registerDevice()
        val rentalId = rent(memberId, deviceId) // 12:00 과금 시작

        clock.advance(Duration.ofMinutes(5))
        postJson("/api/v1/rentals/$rentalId/pause", memberId = memberId).andExpect { jsonPath("$.status") { value("PAUSED") } }
        answerCommands(deviceId, "LOCK", success = true)

        clock.advance(Duration.ofMinutes(20))
        postJson("/api/v1/rentals/$rentalId/resume", memberId = memberId).andExpect { jsonPath("$.status") { value("ACTIVE") } }
        answerCommands(deviceId, "RESUME", success = true)

        clock.advance(Duration.ofMinutes(5)) // 12:30 반납: 30분 중 15분이 50%
        returnDevice(memberId, rentalId).andExpect {
            jsonPath("$.fare.rideFee") { value(15 * 75 + 15 * 150) }
            jsonPath("$.fare.total") { value(1000 + 3375) }
        }
    }

    @Test
    fun `정지 중에도 반납할 수 있고 열린 정지 구간은 반납 시각에 닫힌다`() {
        val memberId = readyMember()
        val rentalId = rent(memberId, registerDevice())
        postJson("/api/v1/rentals/$rentalId/pause", memberId = memberId)
        clock.advance(Duration.ofMinutes(10))

        returnDevice(memberId, rentalId).andExpect {
            jsonPath("$.status") { value("ENDED") }
            jsonPath("$.fare.rideFee") { value(10 * 75) }
        }
        assertThat(jdbc.queryForObject("select count(*) from rental_pauses where ended_at is null", Int::class.java)).isZero()
    }

    @Test
    fun `타는 중이 아니면 정지할 수 없고, 정지 중이 아니면 다시 탈 수 없다`() {
        val memberId = readyMember()
        val rentalId = rent(memberId, registerDevice())

        postJson("/api/v1/rentals/$rentalId/resume", memberId = memberId).andExpect { jsonPath("$.code") { value("RENTAL_NOT_PAUSED") } }
        postJson("/api/v1/rentals/$rentalId/pause", memberId = memberId)
        postJson("/api/v1/rentals/$rentalId/pause", memberId = memberId).andExpect { jsonPath("$.code") { value("RENTAL_NOT_ACTIVE") } }
    }
}
