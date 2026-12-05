package com.whik.presentation.rental

import com.whik.ApiTestSupport
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.get
import java.time.Duration

class RentalApiTest : ApiTestSupport() {
    @Test
    fun `대여하면 기기가 IN_USE가 되고, 반납하면 요금이 확정되고 기기가 반납 위치에서 AVAILABLE이 된다`() {
        val memberId = readyMember()
        val deviceId = registerDevice()

        val rentalId = rent(memberId, deviceId)
        assertThat(deviceStatus(deviceId)).isEqualTo("IN_USE")

        clock.advance(Duration.ofMinutes(10).plusSeconds(30)) // 12:00 KST → 12:10:30, 과금 11분
        returnDevice(memberId, rentalId, latitude = 37.5700, longitude = 126.9800).andExpect {
            status { isOk() }
            jsonPath("$.status") { value("ENDED") }
            jsonPath("$.fare.unlockFee") { value(1000) }
            jsonPath("$.fare.rideFee") { value(11 * 150) }
            jsonPath("$.fare.nightSurcharge") { value(0) }
            jsonPath("$.fare.total") { value(2650) }
        }

        val device = jdbc.queryForMap("select status, latitude from devices where id = ?", deviceId)
        assertThat(device["status"]).isEqualTo("AVAILABLE")
        assertThat(device["latitude"]).isEqualTo(37.5700)
    }

    @Test
    fun `대여 중인 기기는 다른 회원이 대여할 수 없다`() {
        val deviceId = registerDevice()
        rent(readyMember(), deviceId)

        postJson("/api/v1/rentals", """{"deviceId":$deviceId}""", readyMember(name = "김철수", phone = "01011112222")).andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("DEVICE_NOT_RENTABLE") }
        }
    }

    @Test
    fun `대여 자격이 없으면 이유별로 거절한다`() {
        val deviceId = registerDevice()
        val noLicense = join()
        postJson("/api/v1/rentals", """{"deviceId":$deviceId}""", noLicense).andExpect { jsonPath("$.code") { value("LICENSE_REQUIRED") } }

        registerLicense(noLicense)
        postJson("/api/v1/rentals", """{"deviceId":$deviceId}""", noLicense).andExpect { jsonPath("$.code") { value("PAYMENT_METHOD_REQUIRED") } }

        val suspendedLicense = join(name = "김철수", phone = "01011112222").also { registerLicense(it, "112312345699"); registerCard(it) }
        postJson("/api/v1/rentals", """{"deviceId":$deviceId}""", suspendedLicense).andExpect { jsonPath("$.code") { value("LICENSE_REQUIRED") } }

        assertThat(deviceStatus(deviceId)).isEqualTo("AVAILABLE")
    }

    @Test
    fun `이미 이용 중인 대여가 있으면 하나 더 빌릴 수 없다`() {
        val memberId = readyMember()
        rent(memberId, registerDevice("WHIK-0001"))

        postJson("/api/v1/rentals", """{"deviceId":${registerDevice("WHIK-0002")}}""", memberId)
            .andExpect { jsonPath("$.code") { value("ACTIVE_RENTAL_EXISTS") } }
    }

    @Test
    fun `남의 대여는 반납·조회할 수 없고 존재도 알리지 않는다`() {
        val rentalId = rent(readyMember(), registerDevice())
        val other = readyMember(name = "김철수", phone = "01011112222")

        returnDevice(other, rentalId).andExpect { status { isNotFound() } }
        mockMvc.get("/api/v1/rentals/$rentalId") { header("X-Member-Id", other) }.andExpect { status { isNotFound() } }
    }

    @Test
    fun `두 번 반납할 수 없다`() {
        val memberId = readyMember()
        val rentalId = rent(memberId, registerDevice())
        returnDevice(memberId, rentalId)

        returnDevice(memberId, rentalId).andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("RENTAL_NOT_ACTIVE") }
        }
    }

    private fun deviceStatus(deviceId: Long): String = jdbc.queryForObject("select status from devices where id = ?", String::class.java, deviceId)!!
}
