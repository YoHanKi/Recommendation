package com.whik.application.device

import com.whik.domain.common.GeoPoint
import com.whik.domain.device.DeviceRepository
import com.whik.domain.telemetry.LocationReport
import com.whik.domain.telemetry.LocationReportRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class LocationReportService(
    private val deviceRepository: DeviceRepository,
    private val locationReportRepository: LocationReportRepository,
    private val clock: Clock,
) {
    /** 보고 원본은 항상 저장하고, 기기 상태 반영 여부(늦게 온 보고는 무시)는 기기가 정한다. */
    @Transactional
    fun report(
        deviceId: Long,
        command: DeviceCommand.ReportLocation,
    ) {
        val device = deviceRepository.findById(deviceId) ?: throw WhikException(ErrorCode.DEVICE_NOT_FOUND)
        val position = GeoPoint(command.latitude, command.longitude)
        device.applyReport(position, command.batteryLevel, command.reportedAt)
        locationReportRepository.save(LocationReport.of(deviceId, position, command.batteryLevel, command.reportedAt, clock.instant()))
    }
}
