package com.whik.application.rental

import com.whik.domain.command.DeviceCommand
import com.whik.domain.command.DeviceCommandRepository
import com.whik.domain.device.DeviceRepository
import com.whik.domain.operation.FaultCategory
import com.whik.domain.operation.FaultReportRepository
import com.whik.domain.operation.FaultReporting
import com.whik.domain.operation.OperationTaskRepository
import com.whik.domain.promotion.CouponRepository
import com.whik.domain.promotion.CouponStatus
import com.whik.domain.rental.RentalRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/**
 * 대여 중 고장 신고: 그 자리에서 요금 없이 대여를 끝내고, 기기를 대여 중지하고, 수리 작업을 만든다 (규칙은 FaultReporting).
 * 결제는 반납과 같은 이벤트로 이어진다 (0원이라 PG를 부르지 않는다).
 */
@Service
class FaultEndService(
    private val rentalRepository: RentalRepository,
    private val deviceRepository: DeviceRepository,
    private val couponRepository: CouponRepository,
    private val faultReportRepository: FaultReportRepository,
    private val taskRepository: OperationTaskRepository,
    private val commandRepository: DeviceCommandRepository,
    private val eventPublisher: ApplicationEventPublisher,
    private val clock: Clock,
) {
    @Transactional
    fun endByFault(
        memberId: Long,
        rentalId: Long,
        command: RentalCommand.ReportFault,
    ): RentalResult.Detail {
        val rental = rentalRepository.findById(rentalId) ?: throw WhikException(ErrorCode.RENTAL_NOT_FOUND)
        val device = deviceRepository.findById(rental.deviceId) ?: throw WhikException(ErrorCode.DEVICE_NOT_FOUND)
        val now = clock.instant()

        val outcome =
            FaultReporting.duringRental(
                rental, memberId, device, couponRepository.findByRentalIdAndStatus(rentalId, CouponStatus.RESERVED),
                FaultCategory.parse(command.category), command.description, taskRepository.findOpenTypes(device.id), now,
            )
        faultReportRepository.save(outcome.report)
        outcome.task?.let(taskRepository::save)
        commandRepository.save(DeviceCommand.lock(device.id, rental.id, now))
        eventPublisher.publishEvent(outcome.ended)
        return RentalResult.Detail.of(rental, payment = null)
    }
}
