package com.whik.presentation.device

import com.jayway.jsonpath.JsonPath
import com.whik.ApiTestSupport
import com.whik.application.command.DeviceCommandService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.get
import java.time.Duration

class DeviceCommandApiTest : ApiTestSupport() {
    @Autowired
    lateinit var commandService: DeviceCommandService

    @Test
    fun `대여는 잠금 해제 대기로 시작하고, 기기가 응답한 시각부터 과금한다`() {
        val memberId = readyMember()
        val deviceId = registerDevice()

        val rentalId = postJson("/api/v1/rentals", """{"deviceId":$deviceId}""", memberId).read("$.rentalId").toLong()
        assertThat(rentalStatus(rentalId)).isEqualTo("UNLOCKING")
        assertThat(deviceStatus(deviceId)).isEqualTo("IN_USE") // 다른 사람이 못 빌리게 선점

        clock.advance(Duration.ofSeconds(10)) // 기기 응답까지 10초
        assertThat(answerCommands(deviceId, "UNLOCK", success = true)).hasSize(1)
        assertThat(rentalStatus(rentalId)).isEqualTo("ACTIVE")

        clock.advance(Duration.ofMinutes(10)) // 응답 후 정확히 10분 → 10분 과금 (요청부터 셌다면 11분)
        returnDevice(memberId, rentalId).andExpect { jsonPath("$.fare.rideFee") { value(10 * 150) } }
    }

    @Test
    fun `잠금 해제 응답이 없으면 요금 없이 취소되고 쿠폰이 돌아오며, 늦은 응답은 거절한다`() {
        postJson("/api/v1/coupon-policies", """{"name":"무료","discountType":"FREE_UNLOCK","issueType":"CODE","code":"UNLOCKFREE","validDays":7}""")
        val memberId = readyMember()
        val deviceId = registerDevice()
        val couponId = postJson("/api/v1/members/me/coupons", """{"code":"UNLOCKFREE"}""", memberId).read("$.couponId").toLong()
        val rentalId = postJson("/api/v1/rentals", """{"deviceId":$deviceId,"couponId":$couponId}""", memberId).read("$.rentalId").toLong()
        val commandId = deliveredCommandIds(deviceId).single()

        clock.advance(Duration.ofSeconds(16))
        assertThat(commandService.expireOverdue()).isEqualTo(1)

        assertThat(rentalStatus(rentalId)).isEqualTo("CANCELED")
        assertThat(deviceStatus(deviceId)).isEqualTo("AVAILABLE")
        assertThat(jdbc.queryForObject("select status from coupons where id = ?", String::class.java, couponId)).isEqualTo("AVAILABLE")
        postJson("/api/v1/devices/$deviceId/commands/$commandId/ack", """{"success":true}""").andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("COMMAND_EXPIRED") }
        }
        mockMvc.get("/api/v1/rentals/$rentalId") { header("X-Member-Id", memberId) }.andExpect {
            jsonPath("$.status") { value("CANCELED") }
            jsonPath("$.startedAt") { doesNotExist() }
        }
    }

    @Test
    fun `기기가 잠금 해제 실패를 응답하면 취소되고 다시 빌릴 수 있다`() {
        val memberId = readyMember()
        val deviceId = registerDevice()
        val rentalId = postJson("/api/v1/rentals", """{"deviceId":$deviceId}""", memberId).read("$.rentalId").toLong()

        answerCommands(deviceId, "UNLOCK", success = false)

        assertThat(rentalStatus(rentalId)).isEqualTo("CANCELED")
        assertThat(rent(memberId, deviceId)).isNotEqualTo(rentalId) // 진행 중 대여가 없어 바로 다시 빌린다
    }

    @Test
    fun `반납하면 잠금 명령이 나가고, 잠금 실패나 무응답이면 기기를 점검 필요로 둔다`() {
        val memberId = readyMember()
        // PG 응답을 흉내 내지 않아 반납 결제가 거절되면 미납으로 다음 대여가 막히므로, 두 번째 기기는 다른 회원이 빌린다
        val other = readyMember(name = "김철수", phone = "01011112222")
        val failing = registerDevice("WHIK-0001")
        val silent = registerDevice("WHIK-0002", longitude = 126.9790)

        returnDevice(memberId, rent(memberId, failing)).andExpect { status { isOk() } }
        assertThat(answerCommands(failing, "LOCK", success = false)).hasSize(1)
        assertThat(deviceStatus(failing)).isEqualTo("MAINTENANCE")

        returnDevice(other, rent(other, silent)).andExpect { status { isOk() } }
        clock.advance(Duration.ofSeconds(61))
        commandService.expireOverdue()
        assertThat(deviceStatus(silent)).isEqualTo("MAINTENANCE")

        mockMvc.get("/api/v1/devices/nearby?lat=37.5665&lng=126.9780").andExpect { jsonPath("$.length()") { value(0) } }
    }

    @Test
    fun `대여 중 감속 구역에 들어가고 나갈 때만 속도 제한 명령을 보낸다`() {
        // 시청 남쪽 감속 구역 (37.560~37.564)
        registerZone("시청 남쪽 감속", "SLOW_DOWN", listOf(37.560 to 126.975, 37.560 to 126.982, 37.564 to 126.982, 37.564 to 126.975), speedLimitKmh = 10)
        val memberId = readyMember()
        val deviceId = registerDevice()
        rent(memberId, deviceId)

        report(deviceId, 37.562, "2026-12-05T03:00:10Z") // 들어감
        report(deviceId, 37.561, "2026-12-05T03:00:20Z") // 안에서 이동: 명령 없음
        report(deviceId, 37.566, "2026-12-05T03:00:30Z") // 나감

        val body = mockMvc.get("/api/v1/devices/$deviceId/commands").andReturn().response.contentAsString
        val limits = JsonPath.parse(body).read<List<Any?>>("$[?(@.type == 'SET_SPEED_LIMIT')].speedLimitKmh")
        assertThat(limits).containsExactly(10, null)
    }

    @Test
    fun `대여 중이 아닌 기기는 감속 구역에 있어도 명령을 보내지 않는다`() {
        registerZone("감속", "SLOW_DOWN", listOf(37.560 to 126.975, 37.560 to 126.982, 37.564 to 126.982, 37.564 to 126.975), speedLimitKmh = 10)
        val deviceId = registerDevice()

        report(deviceId, 37.562, "2026-12-05T03:00:10Z")

        assertThat(deliveredCommandIds(deviceId)).isEmpty()
    }

    @Test
    fun `응답 전까지는 명령을 다시 내려 주고, 같은 명령에 다시 응답하면 무시한다`() {
        val memberId = readyMember()
        val deviceId = registerDevice()
        val rentalId = postJson("/api/v1/rentals", """{"deviceId":$deviceId}""", memberId).read("$.rentalId").toLong()

        val first = deliveredCommandIds(deviceId)
        assertThat(deliveredCommandIds(deviceId)).isEqualTo(first) // 가져갔지만 응답 전: 다시 내려 줌

        val commandId = first.single()
        postJson("/api/v1/devices/$deviceId/commands/$commandId/ack", """{"success":true}""").andExpect { status { isNoContent() } }
        postJson("/api/v1/devices/$deviceId/commands/$commandId/ack", """{"success":false}""").andExpect { status { isNoContent() } }

        assertThat(rentalStatus(rentalId)).isEqualTo("ACTIVE")
        assertThat(deliveredCommandIds(deviceId)).isEmpty()
        postJson("/api/v1/devices/999/commands/$commandId/ack", """{"success":true}""").andExpect { status { isNotFound() } }
    }

    private fun deliveredCommandIds(deviceId: Long): List<Long> =
        JsonPath.parse(mockMvc.get("/api/v1/devices/$deviceId/commands").andReturn().response.contentAsString)
            .read<List<Any>>("$[*].commandId").map { it.toString().toLong() }

    private fun report(
        deviceId: Long,
        latitude: Double,
        reportedAt: String,
    ) {
        postJson("/api/v1/devices/$deviceId/reports", """{"latitude":$latitude,"longitude":126.9780,"batteryLevel":80,"reportedAt":"$reportedAt"}""")
            .andExpect { status { isNoContent() } }
    }

    private fun rentalStatus(rentalId: Long): String = jdbc.queryForObject("select status from rentals where id = ?", String::class.java, rentalId)!!

    private fun deviceStatus(deviceId: Long): String = jdbc.queryForObject("select status from devices where id = ?", String::class.java, deviceId)!!
}
