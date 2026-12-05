package com.whik.presentation.zone

import com.whik.ApiTestSupport
import org.assertj.core.api.Assertions.assertThat
import org.hamcrest.Matchers.containsInAnyOrder
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get

class ZoneApiTest : ApiTestSupport() {
    // 서울시청 앞 횡단보도를 흉내 낸 주차 금지 구역 (약 110m × 90m)
    private val crosswalk = listOf(37.5660 to 126.9775, 37.5660 to 126.9785, 37.5670 to 126.9785, 37.5670 to 126.9775)

    @Test
    fun `주차 금지 구역에서는 반납되지 않고 대여가 계속되며, 옮겨서 반납하면 된다`() {
        registerZone("시청 앞 횡단보도", "NO_PARKING", crosswalk)
        val memberId = readyMember()
        val rentalId = rent(memberId, registerDevice())

        returnDevice(memberId, rentalId, latitude = 37.5665, longitude = 126.9780).andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("RETURN_IN_NO_PARKING_ZONE") }
        }
        assertThat(rentalStatus(rentalId)).isEqualTo("ACTIVE")

        returnDevice(memberId, rentalId, latitude = 37.5680, longitude = 126.9780).andExpect { status { isOk() } }
        assertThat(rentalStatus(rentalId)).isEqualTo("ENDED")
    }

    @Test
    fun `운영 구역 밖에서는 반납되지 않는다`() {
        val memberId = readyMember()
        val rentalId = rent(memberId, registerDevice())

        returnDevice(memberId, rentalId, latitude = 35.1796, longitude = 129.0756).andExpect { // 부산
            status { isConflict() }
            jsonPath("$.code") { value("RETURN_OUTSIDE_SERVICE_AREA") }
        }
        assertThat(rentalStatus(rentalId)).isEqualTo("ACTIVE")
    }

    @Test
    fun `반납 가능 위치를 미리 확인할 수 있다`() {
        registerZone("시청 앞 횡단보도", "NO_PARKING", crosswalk)

        mockMvc.get("/api/v1/zones/return-check?lat=37.5665&lng=126.9780").andExpect {
            jsonPath("$.returnable") { value(false) }
            jsonPath("$.reason") { value("IN_NO_PARKING_ZONE") }
        }
        mockMvc.get("/api/v1/zones/return-check?lat=37.5680&lng=126.9780").andExpect {
            jsonPath("$.returnable") { value(true) }
            jsonPath("$.reason") { doesNotExist() }
        }
        mockMvc.get("/api/v1/zones/return-check?lat=35.1796&lng=129.0756").andExpect {
            jsonPath("$.reason") { value("OUTSIDE_SERVICE_AREA") }
        }
    }

    @Test
    fun `비활성화한 구역은 판정과 지도 조회에서 빠진다`() {
        val zoneId = registerZone("시청 앞 횡단보도", "NO_PARKING", crosswalk)

        mockMvc.delete("/api/v1/zones/$zoneId").andExpect { status { isNoContent() } }

        mockMvc.get("/api/v1/zones/return-check?lat=37.5665&lng=126.9780").andExpect { jsonPath("$.returnable") { value(true) } }
        mockMvc.get("/api/v1/zones?minLat=37.56&maxLat=37.57&minLng=126.97&maxLng=126.98").andExpect {
            jsonPath("$[*].name") { value(containsInAnyOrder("서울 운영 구역")) }
        }
    }

    @Test
    fun `지도 화면과 겹치는 구역만 돌려주고 화면이 너무 넓으면 400`() {
        registerZone("시청 앞 횡단보도", "NO_PARKING", crosswalk)
        registerZone("한강공원 감속", "SLOW_DOWN", listOf(37.52 to 126.93, 37.52 to 126.95, 37.53 to 126.95, 37.53 to 126.93), speedLimitKmh = 10)

        mockMvc.get("/api/v1/zones?minLat=37.565&maxLat=37.568&minLng=126.976&maxLng=126.980").andExpect {
            jsonPath("$[*].name") { value(containsInAnyOrder("서울 운영 구역", "시청 앞 횡단보도")) }
            jsonPath("$[1].vertices[0]") { value(org.hamcrest.Matchers.contains(37.566, 126.9775)) }
        }
        mockMvc.get("/api/v1/zones?minLat=37.0&maxLat=38.0&minLng=126.9&maxLng=127.0").andExpect { status { isBadRequest() } }
    }

    @Test
    fun `감속 구역은 제한 속도가 있어야 하고, 꼭짓점이 3개 미만이면 400`() {
        postJson("/api/v1/zones", """{"name":"감속","type":"SLOW_DOWN","vertices":[{"latitude":37.5,"longitude":127.0},{"latitude":37.6,"longitude":127.0},{"latitude":37.6,"longitude":127.1}]}""")
            .andExpect { status { isBadRequest() } }
        postJson("/api/v1/zones", """{"name":"선","type":"NO_PARKING","vertices":[{"latitude":37.5,"longitude":127.0},{"latitude":37.6,"longitude":127.0}]}""")
            .andExpect { status { isBadRequest() } }
    }

    private fun rentalStatus(rentalId: Long): String = jdbc.queryForObject("select status from rentals where id = ?", String::class.java, rentalId)!!
}
