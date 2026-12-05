package com.whik.domain.operation

import com.whik.domain.common.GeoPoint
import com.whik.domain.device.Device
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class TaskGenerationPolicyTest {
    private val t0 = Instant.parse("2026-12-05T00:00:00Z")
    private val here = GeoPoint(37.5665, 126.9780)

    private fun reported(
        battery: Int,
        at: Instant,
    ) = Device.register("S1", here, battery, t0).apply { applyReport(here, battery, at) }

    private fun typesOf(
        device: Device,
        openTypes: Set<TaskType> = emptySet(),
        now: Instant,
    ) = TaskGenerationPolicy.tasksFor(device, openTypes, now).map { it.type to it.reason }

    @Test
    fun `배터리 부족이면 배터리 교체`() {
        val now = t0.plusSeconds(60)
        assertThat(typesOf(reported(10, now), now = now)).containsExactly(TaskType.BATTERY_SWAP to TaskReason.LOW_BATTERY)
    }

    @Test
    fun `30분 넘게 보고가 없으면 점검, 48시간 넘게 대기하면 재배치`() {
        val device = reported(80, t0)

        assertThat(typesOf(device, now = t0.plus(Duration.ofMinutes(29)))).isEmpty()
        assertThat(typesOf(device, now = t0.plus(Duration.ofMinutes(30)))).containsExactly(TaskType.INSPECTION to TaskReason.NO_SIGNAL)
        assertThat(typesOf(device, now = t0.plus(Duration.ofHours(48))))
            .containsExactlyInAnyOrder(TaskType.INSPECTION to TaskReason.NO_SIGNAL, TaskType.REBALANCE to TaskReason.IDLE)
    }

    @Test
    fun `대여 중지 기기는 점검, 단 수리 작업이 열려 있으면 만들지 않는다`() {
        val device = reported(80, t0).apply { stopForRepair() }

        assertThat(typesOf(device, now = t0)).containsExactly(TaskType.INSPECTION to TaskReason.OUT_OF_SERVICE)
        assertThat(typesOf(device, setOf(TaskType.REPAIR), now = t0)).isEmpty()
    }

    @Test
    fun `같은 종류의 열린 작업이 있으면 만들지 않는다`() {
        val now = t0.plusSeconds(60)

        assertThat(typesOf(reported(10, now), setOf(TaskType.BATTERY_SWAP), now)).isEmpty()
    }
}
