package com.whik.presentation.device

import com.whik.ApiTestSupport
import org.assertj.core.api.Assertions.assertThat
import org.hamcrest.Matchers.contains
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.get

class DeviceApiTest : ApiTestSupport() {
    // 서울시청 근처. 위도 0.001도 ≈ 111m, 이 위도에서 경도 0.001도 ≈ 88m
    private val lat = 37.5665
    private val lng = 126.9780

    @Test
    fun `주변 조회는 반경 안의 대여 가능 기기만 가까운 순으로 돌려준다`() {
        registerDevice("FAR-200M", lat + 0.0018, lng) // 약 200m
        registerDevice("NEAR-100M", lat + 0.0009, lng) // 약 100m
        registerDevice("CORNER", lat + 0.0025, lng + 0.0031) // 사각형(300m) 안이지만 실제 거리 약 380m
        registerDevice("LOW-BAT", lat, lng + 0.0001, batteryLevel = 10) // 배터리 부족
        registerDevice("OUT-1KM", lat + 0.009, lng) // 약 1km

        mockMvc.get("/api/v1/devices/nearby?lat=$lat&lng=$lng&radius=300").andExpect {
            status { isOk() }
            jsonPath("$[*].serialNumber") { value(contains("NEAR-100M", "FAR-200M")) }
            jsonPath("$[0].distanceMeters") { value(100) }
        }
    }

    @Test
    fun `반경은 2km를 넘을 수 없고, 좌표가 없으면 400`() {
        mockMvc.get("/api/v1/devices/nearby?lat=$lat&lng=$lng&radius=5000").andExpect { status { isBadRequest() } }
        mockMvc.get("/api/v1/devices/nearby?lng=$lng").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_REQUEST") }
        }
    }

    @Test
    fun `반경을 생략하면 500m로 찾는다`() {
        registerDevice("NEAR-400M", lat + 0.0036, lng)
        registerDevice("FAR-600M", lat + 0.0054, lng)

        mockMvc.get("/api/v1/devices/nearby?lat=$lat&lng=$lng").andExpect {
            jsonPath("$[*].serialNumber") { value(contains("NEAR-400M")) }
        }
    }

    @Test
    fun `같은 시리얼 번호는 두 번 등록할 수 없다`() {
        registerDevice("WHIK-0001")

        postJson("/api/v1/devices", """{"serialNumber":"WHIK-0001","latitude":$lat,"longitude":$lng,"batteryLevel":80}""")
            .andExpect { status { isConflict() } }
    }

    @Test
    fun `보고로 위치와 배터리가 바뀌고 늦게 도착한 보고는 기기 상태에 반영하지 않는다`() {
        val deviceId = registerDevice(batteryLevel = 80)

        report(deviceId, lat + 0.001, 15, "2026-12-05T01:00:10Z")
        report(deviceId, lat + 0.002, 90, "2026-12-05T01:00:00Z") // 10초 이른 보고가 늦게 도착

        val device = jdbc.queryForMap("select status, battery_level, latitude from devices where id = ?", deviceId)
        assertThat(device["status"]).isEqualTo("LOW_BATTERY")
        assertThat(device["battery_level"]).isEqualTo(15)
        assertThat(device["latitude"]).isEqualTo(lat + 0.001)
        assertThat(jdbc.queryForObject("select count(*) from location_reports where device_id = ?", Int::class.java, deviceId))
            .isEqualTo(2)
    }

    @Test
    fun `없는 기기의 보고는 404`() {
        postJson("/api/v1/devices/999/reports", """{"latitude":$lat,"longitude":$lng,"batteryLevel":50,"reportedAt":"2026-12-05T01:00:00Z"}""")
            .andExpect { status { isNotFound() } }
    }

    private fun report(
        deviceId: Long,
        latitude: Double,
        battery: Int,
        reportedAt: String,
    ) {
        postJson(
            "/api/v1/devices/$deviceId/reports",
            """{"latitude":$latitude,"longitude":$lng,"batteryLevel":$battery,"reportedAt":"$reportedAt"}""",
        ).andExpect { status { isNoContent() } }
    }
}
