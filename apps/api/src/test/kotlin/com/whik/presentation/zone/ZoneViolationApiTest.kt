package com.whik.presentation.zone

import com.jayway.jsonpath.JsonPath
import com.whik.ApiTestSupport
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.untilAsserted
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.get
import java.time.Duration

class ZoneViolationApiTest : ApiTestSupport() {
    // 시청 남쪽 운행 금지 구역 (위도 37.560~37.564)
    private val noRiding = listOf(37.560 to 126.975, 37.560 to 126.982, 37.564 to 126.982, 37.564 to 126.975)
    private var seq = 0

    @Test
    fun `운행 금지 구역에 들어가면 경고, 30초 넘게 머물면 감속, 나오면 기록을 닫고 원래 속도로`() {
        registerZone("공원 산책로", "NO_RIDING", noRiding)
        val memberId = readyMember()
        val deviceId = registerDevice()
        val rentalId = rent(memberId, deviceId)

        report(deviceId, 37.562) // 들어감
        clock.advance(Duration.ofSeconds(20))
        report(deviceId, 37.561) // 20초: 아직 감속 안 함
        clock.advance(Duration.ofSeconds(11))
        report(deviceId, 37.561) // 31초: 감속
        report(deviceId, 37.566) // 나감

        assertThat(commands(deviceId)).containsExactly("WARN" to null, "SET_SPEED_LIMIT" to 5, "SET_SPEED_LIMIT" to null)
        mockMvc.get("/api/v1/rentals/$rentalId/zone-violations").andExpect {
            jsonPath("$.length()") { value(1) }
            jsonPath("$[0].slowedDown") { value(true) }
            jsonPath("$[0].exitedAt") { exists() }
        }
    }

    @Test
    fun `운행 금지 구역 안에서 반납하면 위반 기록이 닫힌다`() {
        registerZone("공원 산책로", "NO_RIDING", noRiding)
        val memberId = readyMember()
        val deviceId = registerDevice()
        val rentalId = rent(memberId, deviceId)
        report(deviceId, 37.562)

        returnDevice(memberId, rentalId, latitude = 37.562, longitude = 126.978).andExpect { status { isOk() } }

        await atMost Duration.ofSeconds(10) untilAsserted {
            assertThat(jdbc.queryForObject("select count(*) from zone_violations where exited_at is null", Int::class.java)).isZero()
        }
    }

    @Test
    fun `대여 중이 아니면 운행 금지 구역에 있어도 기록하지 않는다`() {
        registerZone("공원 산책로", "NO_RIDING", noRiding)
        val deviceId = registerDevice()

        report(deviceId, 37.562)

        assertThat(commands(deviceId)).isEmpty()
        assertThat(jdbc.queryForObject("select count(*) from zone_violations", Int::class.java)).isZero()
    }

    private fun report(
        deviceId: Long,
        latitude: Double,
    ) {
        val reportedAt = clock.instant().plusMillis((++seq).toLong()) // 같은 시각 보고는 무시되므로 조금씩 늘린다
        postJson("/api/v1/devices/$deviceId/reports", """{"latitude":$latitude,"longitude":126.9780,"batteryLevel":80,"reportedAt":"$reportedAt"}""")
            .andExpect { status { isNoContent() } }
    }

    private fun commands(deviceId: Long): List<Pair<String, Int?>> {
        val body = mockMvc.get("/api/v1/devices/$deviceId/commands").andReturn().response.contentAsString
        val types = JsonPath.parse(body).read<List<String>>("$[*].type")
        val limits = JsonPath.parse(body).read<List<Int?>>("$[*].speedLimitKmh")
        return types.zip(limits).filter { it.first != "UNLOCK" }
    }
}
