package com.whik.application.device

import com.whik.domain.command.DeviceCommandRepository
import com.whik.domain.command.RideZoneControl
import com.whik.domain.common.GeoPoint
import com.whik.domain.device.Device
import com.whik.domain.device.DeviceRepository
import com.whik.domain.rental.RentalRepository
import com.whik.domain.telemetry.LocationReport
import com.whik.domain.telemetry.LocationReportRepository
import com.whik.domain.zone.ZoneRepository
import com.whik.domain.zone.ZoneViolationRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant

@Service
class LocationReportService(
    private val deviceRepository: DeviceRepository,
    private val locationReportRepository: LocationReportRepository,
    private val zoneRepository: ZoneRepository,
    private val commandRepository: DeviceCommandRepository,
    private val rentalRepository: RentalRepository,
    private val violationRepository: ZoneViolationRepository,
    private val clock: Clock,
) {
    /**
     * 보고 원본은 항상 저장하고, 기기 상태 반영 여부(늦게 온 보고는 무시)는 기기가 정한다.
     * 대여 중이면 구역 규칙(감속, 운행 금지 경고·감속)을 적용한다 (보고마다 구역 판정: P4 측정 대상).
     */
    @Transactional
    fun report(
        deviceId: Long,
        command: DeviceCommand.ReportLocation,
    ) {
        val device = deviceRepository.findById(deviceId) ?: throw WhikException(ErrorCode.DEVICE_NOT_FOUND)
        val position = GeoPoint(command.latitude, command.longitude)
        val now = clock.instant()
        if (device.applyReport(position, command.batteryLevel, command.reportedAt) && device.isInUse()) applyZoneRules(device, now)
        locationReportRepository.save(LocationReport.of(deviceId, position, command.batteryLevel, command.reportedAt, now))
    }

    private fun applyZoneRules(
        device: Device,
        now: Instant,
    ) {
        val rental = rentalRepository.findActiveByDeviceId(device.id)
        val outcome =
            RideZoneControl.onReport(
                device, rental?.id, rental?.let { violationRepository.findOpenByRentalId(it.id) },
                zoneRepository.findActiveCandidates(device.position), now,
            )
        outcome.newViolation?.let(violationRepository::save)
        outcome.commands.forEach(commandRepository::save)
    }
}
