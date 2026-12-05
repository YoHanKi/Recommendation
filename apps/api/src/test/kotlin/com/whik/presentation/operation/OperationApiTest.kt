package com.whik.presentation.operation

import com.whik.ApiTestSupport
import com.whik.application.operation.TaskGenerationService
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.untilAsserted
import org.hamcrest.Matchers.contains
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.get
import java.time.Duration

class OperationApiTest : ApiTestSupport() {
    @Autowired
    lateinit var taskGenerationService: TaskGenerationService

    @Test
    fun `대여 중 고장 신고는 요금 없이 대여를 끝내고, 기기를 멈추고, 수리 작업과 잠금 명령을 만든다`() {
        postJson("/api/v1/coupon-policies", """{"name":"무료","discountType":"FREE_UNLOCK","issueType":"CODE","code":"FAULTFREE","validDays":7}""")
        val memberId = readyMember()
        val deviceId = registerDevice()
        val couponId = postJson("/api/v1/members/me/coupons", """{"code":"FAULTFREE"}""", memberId).read("$.couponId").toLong()
        val rentalId = rent(memberId, deviceId, couponId)
        clock.advance(Duration.ofMinutes(5))

        postJson("/api/v1/rentals/$rentalId/fault", """{"category":"BRAKE","description":"브레이크가 안 들어요"}""", memberId).andExpect {
            status { isOk() }
            jsonPath("$.status") { value("ENDED") }
            jsonPath("$.endReason") { value("FAULT") }
            jsonPath("$.fare.total") { value(0) }
        }

        assertThat(deviceStatus(deviceId)).isEqualTo("MAINTENANCE")
        assertThat(couponStatus(couponId)).isEqualTo("AVAILABLE")
        assertThat(jdbc.queryForList("select type from operation_tasks where device_id = ?", String::class.java, deviceId)).containsExactly("REPAIR")
        assertThat(answerCommands(deviceId, "LOCK", success = true)).hasSize(1)
        await atMost Duration.ofSeconds(10) untilAsserted {
            assertThat(jdbc.queryForList("select status from payments where rental_id = ?", String::class.java, rentalId)).containsExactly("APPROVED")
        }
    }

    @Test
    fun `기기 고장 신고는 기기를 멈추고 수리 작업을 하나만 만든다`() {
        val reporter = join()
        val deviceId = registerDevice()

        reportFault(reporter, deviceId).andExpect { jsonPath("$.taskCreated") { value(true) } }
        reportFault(reporter, deviceId).andExpect { jsonPath("$.taskCreated") { value(false) } }

        assertThat(deviceStatus(deviceId)).isEqualTo("MAINTENANCE")
        assertThat(jdbc.queryForObject("select count(*) from fault_reports where device_id = ?", Int::class.java, deviceId)).isEqualTo(2)
        assertThat(jdbc.queryForObject("select count(*) from operation_tasks where device_id = ?", Int::class.java, deviceId)).isEqualTo(1)
    }

    @Test
    fun `다른 사람이 타는 기기를 신고하면 기기는 그대로 두고 작업만 남긴다`() {
        val rider = readyMember()
        val deviceId = registerDevice()
        rent(rider, deviceId)

        reportFault(join(name = "김철수", phone = "01011112222"), deviceId).andExpect { status { isCreated() } }

        assertThat(deviceStatus(deviceId)).isEqualTo("IN_USE")
        assertThat(jdbc.queryForList("select type from operation_tasks where device_id = ?", String::class.java, deviceId)).containsExactly("REPAIR")
    }

    @Test
    fun `규칙 배치는 배터리 부족·대여 중지 기기에 작업을 만들고, 다시 돌려도 중복으로 만들지 않는다`() {
        val lowBattery = registerDevice("LOW", batteryLevel = 10)
        val stopped = registerDevice("STOP", longitude = 126.9790)
        registerDevice("OK", longitude = 126.9800)
        jdbc.update("update devices set status = 'MAINTENANCE' where id = ?", stopped)

        assertThat(taskGenerationService.generate()).isEqualTo(2)
        assertThat(taskGenerationService.generate()).isZero()

        assertThat(taskTypes()).containsExactlyInAnyOrder("$lowBattery:BATTERY_SWAP", "$stopped:INSPECTION")
    }

    @Test
    fun `보고가 30분 넘게 없으면 점검, 48시간 넘게 대여가 없으면 재배치`() {
        val deviceId = registerDevice()

        clock.advance(Duration.ofMinutes(31))
        taskGenerationService.generate()
        assertThat(taskTypes()).containsExactly("$deviceId:INSPECTION")

        clock.advance(Duration.ofHours(48))
        taskGenerationService.generate()
        assertThat(taskTypes()).containsExactlyInAnyOrder("$deviceId:INSPECTION", "$deviceId:REBALANCE")
    }

    @Test
    fun `작업 목록은 우선순위 순, 같은 순위는 운영자 위치에서 가까운 순`() {
        val far = registerDevice("FAR-LOW", latitude = 37.5800, batteryLevel = 10)
        val near = registerDevice("NEAR-LOW", latitude = 37.5670, batteryLevel = 10)
        val broken = registerDevice("BROKEN", latitude = 37.5900)
        taskGenerationService.generate()
        reportFault(join(), broken)

        mockMvc.get("/api/v1/operation-tasks?lat=37.5665&lng=126.9780").andExpect {
            jsonPath("$[*].deviceId") { value(contains(broken.toInt(), near.toInt(), far.toInt())) }
            jsonPath("$[0].type") { value("REPAIR") }
            jsonPath("$[1].distanceMeters") { value(56) }
        }
    }

    @Test
    fun `맡은 운영자만 완료할 수 있고, 완료하면 기기가 복구된다`() {
        val lowBattery = registerDevice("LOW", batteryLevel = 10)
        val broken = registerDevice("BROKEN", longitude = 126.9790)
        taskGenerationService.generate()
        reportFault(join(), broken)
        val swapTask = taskIdOf(lowBattery, "BATTERY_SWAP")
        val repairTask = taskIdOf(broken, "REPAIR")

        postJson("/api/v1/operation-tasks/$swapTask/assign", """{"operatorId":1}""").andExpect { jsonPath("$.status") { value("ASSIGNED") } }
        postJson("/api/v1/operation-tasks/$swapTask/assign", """{"operatorId":2}""").andExpect { jsonPath("$.code") { value("TASK_NOT_ASSIGNABLE") } }
        postJson("/api/v1/operation-tasks/$swapTask/complete", """{"operatorId":2}""").andExpect { jsonPath("$.code") { value("TASK_NOT_ASSIGNED_TO_OPERATOR") } }
        postJson("/api/v1/operation-tasks/$swapTask/complete", """{"operatorId":1}""").andExpect { jsonPath("$.status") { value("DONE") } }

        postJson("/api/v1/operation-tasks/$repairTask/assign", """{"operatorId":1}""")
        postJson("/api/v1/operation-tasks/$repairTask/complete", """{"operatorId":1}""")

        val swapped = jdbc.queryForMap("select status, battery_level from devices where id = ?", lowBattery)
        assertThat(swapped["status"]).isEqualTo("AVAILABLE")
        assertThat(swapped["battery_level"]).isEqualTo(100)
        assertThat(deviceStatus(broken)).isEqualTo("AVAILABLE")
    }

    @Test
    fun `재배치 완료에는 옮긴 위치가 필요하다`() {
        val deviceId = registerDevice()
        clock.advance(Duration.ofHours(49))
        report(deviceId) // 통신은 살아 있고 대여만 없다
        taskGenerationService.generate()
        val taskId = taskIdOf(deviceId, "REBALANCE")
        postJson("/api/v1/operation-tasks/$taskId/assign", """{"operatorId":1}""")

        postJson("/api/v1/operation-tasks/$taskId/complete", """{"operatorId":1}""").andExpect { jsonPath("$.code") { value("RELOCATION_POSITION_REQUIRED") } }
        postJson("/api/v1/operation-tasks/$taskId/complete", """{"operatorId":1,"latitude":37.5000,"longitude":127.0300}""")
            .andExpect { jsonPath("$.status") { value("DONE") } }

        assertThat(jdbc.queryForObject("select latitude from devices where id = ?", Double::class.java, deviceId)).isEqualTo(37.5)
    }

    private fun reportFault(
        memberId: Long,
        deviceId: Long,
    ) = postJson("/api/v1/devices/$deviceId/fault-reports", """{"category":"TIRE"}""", memberId)

    private fun report(deviceId: Long) {
        postJson("/api/v1/devices/$deviceId/reports", """{"latitude":37.5665,"longitude":126.9780,"batteryLevel":80,"reportedAt":"${clock.instant()}"}""")
    }

    private fun taskTypes(): List<String> =
        jdbc.queryForList("select device_id || ':' || type from operation_tasks order by id", String::class.java).filterNotNull()

    private fun taskIdOf(
        deviceId: Long,
        type: String,
    ): Long = jdbc.queryForObject("select id from operation_tasks where device_id = ? and type = ?", Long::class.java, deviceId, type)!!

    private fun deviceStatus(deviceId: Long): String = jdbc.queryForObject("select status from devices where id = ?", String::class.java, deviceId)!!

    private fun couponStatus(couponId: Long): String = jdbc.queryForObject("select status from coupons where id = ?", String::class.java, couponId)!!
}
