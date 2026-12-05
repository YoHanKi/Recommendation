package com.whik.domain.operation

import com.whik.domain.device.Device
import com.whik.domain.promotion.Coupon
import com.whik.domain.rental.Rental
import com.whik.domain.rental.RentalEnded
import java.time.Instant

/**
 * 고장 신고 규칙. 대여·기기·쿠폰·운영 작업을 함께 바꾸므로 정책 object로 둔다.
 *
 * - 대여 중 신고: 기기의 마지막 보고 위치에서 대여를 끝내고 요금은 받지 않는다(기획서 5.2). 묶인 쿠폰은 돌려준다
 *   (반납 구역 검사를 하지 않는다: 고장 난 기기는 탈 수 없다)
 * - 기기는 대여를 중지하고, 열린 수리 작업이 없으면 만든다 (여러 번 신고돼도 작업은 하나)
 * - 대여 중이 아닌 기기 신고: 다른 사람이 타는 중이면 기기는 그대로 두고 신고와 작업만 남긴다
 */
object FaultReporting {
    data class DuringRental(
        val ended: RentalEnded,
        val report: FaultReport,
        val task: OperationTask?,
    )

    data class OnDevice(
        val report: FaultReport,
        val task: OperationTask?,
    )

    fun duringRental(
        rental: Rental,
        memberId: Long,
        device: Device,
        reservedCoupon: Coupon?,
        category: FaultCategory,
        description: String?,
        openTypes: Set<TaskType>,
        at: Instant,
    ): DuringRental {
        val ended = rental.endByFault(memberId, at, device.position)
        device.endRental(device.position, at)
        device.stopForRepair()
        reservedCoupon?.release()
        return DuringRental(
            ended,
            FaultReport.of(device.id, memberId, rental.id, category, description, at),
            repairTaskIfNone(device, openTypes, at),
        )
    }

    fun onDevice(
        device: Device,
        reporterId: Long,
        category: FaultCategory,
        description: String?,
        openTypes: Set<TaskType>,
        at: Instant,
    ): OnDevice {
        if (!device.isInUse()) device.stopForRepair()
        return OnDevice(FaultReport.of(device.id, reporterId, null, category, description, at), repairTaskIfNone(device, openTypes, at))
    }

    private fun repairTaskIfNone(
        device: Device,
        openTypes: Set<TaskType>,
        at: Instant,
    ): OperationTask? =
        if (TaskType.REPAIR in openTypes) null else OperationTask.create(device.id, TaskType.REPAIR, TaskReason.FAULT_REPORT, device.position, at)
}
