package com.whik.application.operation

import com.whik.domain.device.DeviceRepository
import com.whik.domain.operation.FaultCategory
import com.whik.domain.operation.FaultReportRepository
import com.whik.domain.operation.FaultReporting
import com.whik.domain.operation.OperationTaskRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/** 대여 중이 아닐 때의 고장 신고 (지나가다 발견). 대여 중 신고는 FaultEndService */
@Service
class FaultReportService(
    private val deviceRepository: DeviceRepository,
    private val faultReportRepository: FaultReportRepository,
    private val taskRepository: OperationTaskRepository,
    private val clock: Clock,
) {
    @Transactional
    fun report(
        reporterId: Long,
        deviceId: Long,
        command: OperationCommand.ReportFault,
    ): OperationResult.FaultReport {
        val device = deviceRepository.findById(deviceId) ?: throw WhikException(ErrorCode.DEVICE_NOT_FOUND)
        val outcome =
            FaultReporting.onDevice(
                device, reporterId, FaultCategory.parse(command.category), command.description, taskRepository.findOpenTypes(deviceId), clock.instant(),
            )
        val report = faultReportRepository.save(outcome.report)
        outcome.task?.let(taskRepository::save)
        return OperationResult.FaultReport(report.id, deviceId, taskCreated = outcome.task != null)
    }
}
