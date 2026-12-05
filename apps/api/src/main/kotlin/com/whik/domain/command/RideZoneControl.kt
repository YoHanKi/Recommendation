package com.whik.domain.command

import com.whik.domain.device.Device
import com.whik.domain.zone.SpeedZonePolicy
import com.whik.domain.zone.Zone
import com.whik.domain.zone.ZoneType
import com.whik.domain.zone.ZoneViolation
import java.time.Duration
import java.time.Instant

/**
 * 대여 중 위치 보고마다 구역 규칙을 적용한다 (기획서 5.5). 기기·구역·위반 기록을 함께 보므로 정책 object로 둔다.
 *
 * - 운행 금지 구역: 들어가면 경고 명령 + 위반 기록, [NO_RIDING_GRACE] 넘게 머물면 [NO_RIDING_SPEED_LIMIT_KMH]로 감속, 나오면 기록을 닫는다
 * - 제한 속도 = min(감속 구역 제한, 운행 금지 감속). 바뀔 때만 명령한다
 */
object RideZoneControl {
    /** 가정값 */
    const val NO_RIDING_SPEED_LIMIT_KMH = 5
    val NO_RIDING_GRACE: Duration = Duration.ofSeconds(30)

    data class Outcome(
        val newViolation: ZoneViolation?,
        val commands: List<DeviceCommand>,
    )

    /**
     * @param rentalId 기기의 진행 중 대여 (없으면 위반을 기록하지 않는다)
     * @param openViolation 이 대여의 열린 위반 기록
     */
    fun onReport(
        device: Device,
        rentalId: Long?,
        openViolation: ZoneViolation?,
        candidates: List<Zone>,
        now: Instant,
    ): Outcome {
        val position = device.position
        val noRidingZone = candidates.firstOrNull { it.type == ZoneType.NO_RIDING && it.contains(position) }
        val commands = mutableListOf<DeviceCommand>()
        var newViolation: ZoneViolation? = null

        if (noRidingZone != null && openViolation == null && rentalId != null) {
            newViolation = ZoneViolation.enter(rentalId, device.id, noRidingZone.id, now)
            commands += DeviceCommand.warn(device.id, now)
        } else if (noRidingZone == null && openViolation != null) {
            openViolation.close(now)
        } else if (noRidingZone != null && openViolation != null && !now.isBefore(openViolation.enteredAt.plus(NO_RIDING_GRACE))) {
            openViolation.markSlowedDown()
        }

        val slowedForNoRiding = openViolation?.isOpen() == true && openViolation.slowedDown
        val desired = listOfNotNull(SpeedZonePolicy.limitAt(position, candidates), NO_RIDING_SPEED_LIMIT_KMH.takeIf { slowedForNoRiding }).minOrNull()
        SpeedLimitCommandPolicy.commandFor(device, desired, now)?.let(commands::add)
        return Outcome(newViolation, commands)
    }
}
