package com.whik.presentation.rental

import com.whik.ApiTestSupport
import com.whik.application.rental.ReservationService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import java.time.Duration

class ReservationApiTest : ApiTestSupport() {
    @Autowired
    lateinit var reservationService: ReservationService

    @Test
    fun `예약한 기기는 다른 사람이 빌리거나 예약할 수 없고 주변 조회에도 안 보이며, 예약한 사람은 빌릴 수 있다`() {
        val owner = readyMember()
        val other = readyMember(name = "김철수", phone = "01011112222")
        val deviceId = registerDevice()

        val reservationId = reserve(owner, deviceId).read("$.reservationId").toLong()
        assertThat(deviceStatus(deviceId)).isEqualTo("RESERVED")
        postJson("/api/v1/rentals", """{"deviceId":$deviceId}""", other).andExpect { jsonPath("$.code") { value("DEVICE_NOT_RENTABLE") } }
        reserve(other, deviceId).andExpect { jsonPath("$.code") { value("DEVICE_NOT_RENTABLE") } }
        mockMvc.get("/api/v1/devices/nearby?lat=37.5665&lng=126.9780").andExpect { jsonPath("$.length()") { value(0) } }

        rent(owner, deviceId)
        assertThat(reservationStatus(reservationId)).isEqualTo("USED")
        assertThat(deviceStatus(deviceId)).isEqualTo("IN_USE")
    }

    @Test
    fun `예약을 취소하거나 10분이 지나면 기기가 풀린다`() {
        val memberId = readyMember()
        val cancelled = registerDevice("WHIK-0001")
        val lapsed = registerDevice("WHIK-0002", longitude = 126.9790)

        val first = reserve(memberId, cancelled).read("$.reservationId").toLong()
        mockMvc.delete("/api/v1/reservations/$first") { header("X-Member-Id", memberId) }.andExpect { status { isNoContent() } }
        assertThat(deviceStatus(cancelled)).isEqualTo("AVAILABLE")

        val second = reserve(memberId, lapsed).read("$.reservationId").toLong()
        clock.advance(Duration.ofMinutes(10))
        assertThat(reservationService.expireOverdue()).isEqualTo(1)
        assertThat(reservationStatus(second)).isEqualTo("EXPIRED")
        assertThat(deviceStatus(lapsed)).isEqualTo("AVAILABLE")
    }

    @Test
    fun `예약 중에는 다른 기기를 빌리거나 예약할 수 없다`() {
        val memberId = readyMember()
        reserve(memberId, registerDevice("WHIK-0001"))
        val another = registerDevice("WHIK-0002", longitude = 126.9790)

        postJson("/api/v1/rentals", """{"deviceId":$another}""", memberId).andExpect { jsonPath("$.code") { value("RESERVATION_EXISTS") } }
        reserve(memberId, another).andExpect { jsonPath("$.code") { value("RESERVATION_EXISTS") } }
    }

    @Test
    fun `시간이 지났지만 아직 만료 처리되지 않은 예약이 있어도 새로 예약하고 빌릴 수 있다`() {
        val memberId = readyMember()
        val old = registerDevice("WHIK-0001")
        val next = registerDevice("WHIK-0002", longitude = 126.9790)
        reserve(memberId, old)
        clock.advance(Duration.ofMinutes(11)) // 만료 배치는 아직 안 돌았다

        reserve(memberId, next).andExpect { status { isCreated() } }
        assertThat(deviceStatus(old)).isEqualTo("AVAILABLE")
        rent(memberId, next)
        assertThat(deviceStatus(next)).isEqualTo("IN_USE")
    }

    @Test
    fun `남의 예약은 취소할 수 없다`() {
        val reservationId = reserve(readyMember(), registerDevice()).read("$.reservationId").toLong()

        mockMvc.delete("/api/v1/reservations/$reservationId") { header("X-Member-Id", join(name = "김철수", phone = "01011112222")) }
            .andExpect { status { isNotFound() } }
    }

    private fun reserve(
        memberId: Long,
        deviceId: Long,
    ) = postJson("/api/v1/reservations", """{"deviceId":$deviceId}""", memberId)

    private fun deviceStatus(deviceId: Long): String = jdbc.queryForObject("select status from devices where id = ?", String::class.java, deviceId)!!

    private fun reservationStatus(id: Long): String = jdbc.queryForObject("select status from reservations where id = ?", String::class.java, id)!!
}
