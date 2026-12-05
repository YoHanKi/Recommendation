package com.whik.application.device

import com.whik.domain.command.DeviceCommandRepository
import com.whik.domain.command.SpeedLimitCommandPolicy
import com.whik.domain.common.GeoPoint
import com.whik.domain.device.DeviceRepository
import com.whik.domain.telemetry.LocationReport
import com.whik.domain.telemetry.LocationReportRepository
import com.whik.domain.zone.SpeedZonePolicy
import com.whik.domain.zone.ZoneRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class LocationReportService(
    private val deviceRepository: DeviceRepository,
    private val locationReportRepository: LocationReportRepository,
    private val zoneRepository: ZoneRepository,
    private val commandRepository: DeviceCommandRepository,
    private val clock: Clock,
) {
    /**
     * 보고 원본은 항상 저장하고, 기기 상태 반영 여부(늦게 온 보고는 무시)는 기기가 정한다.
     * 대여 중이면 감속 구역을 판정해, 제한 속도가 바뀔 때만 속도 제한 명령을 남긴다 (보고마다 구역 판정: P4 측정 대상).
     */
    @Transactional
    fun report(
        deviceId: Long,
        command: DeviceCommand.ReportLocation,
    ) {
        val device = deviceRepository.findById(deviceId) ?: throw WhikException(ErrorCode.DEVICE_NOT_FOUND)
        val position = GeoPoint(command.latitude, command.longitude)
        val now = clock.instant()
        if (device.applyReport(position, command.batteryLevel, command.reportedAt) && device.isInUse()) {
            val desiredLimit = SpeedZonePolicy.limitAt(position, zoneRepository.findActiveCandidates(position))
            SpeedLimitCommandPolicy.commandFor(device, desiredLimit, now)?.let(commandRepository::save)
        }
        locationReportRepository.save(LocationReport.of(deviceId, position, command.batteryLevel, command.reportedAt, now))
    }
}
