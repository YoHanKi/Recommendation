package com.whik.application.command

import com.whik.domain.command.CommandCompletion
import com.whik.domain.command.DeviceCommand
import com.whik.domain.command.DeviceCommandRepository
import com.whik.domain.device.Device
import com.whik.domain.device.DeviceRepository
import com.whik.domain.promotion.Coupon
import com.whik.domain.promotion.CouponRepository
import com.whik.domain.promotion.CouponStatus
import com.whik.domain.rental.Rental
import com.whik.domain.rental.RentalRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import com.whik.support.tx.TransactionRunner
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/**
 * 기기 명령: 기기가 가져가기(폴링), 기기 응답, 시간 초과 처리.
 * 결과를 대여·기기·쿠폰에 반영하는 규칙은 CommandCompletion이 갖는다.
 */
@Service
class DeviceCommandService(
    private val commandRepository: DeviceCommandRepository,
    private val deviceRepository: DeviceRepository,
    private val rentalRepository: RentalRepository,
    private val couponRepository: CouponRepository,
    private val tx: TransactionRunner,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** 기기가 실행할 명령을 가져간다. 가져간 명령은 SENT가 되지만, 응답 전이면 다음에도 다시 내려 준다 */
    @Transactional
    fun deliver(deviceId: Long): List<CommandResult.Command> {
        findDevice(deviceId)
        val now = clock.instant()
        return commandRepository.findDeliverable(deviceId, now).onEach { it.markSent(now) }.map(CommandResult.Command::from)
    }

    @Transactional
    fun acknowledge(
        deviceId: Long,
        commandId: Long,
        success: Boolean,
    ) {
        val command = commandRepository.findByIdAndDeviceId(commandId, deviceId) ?: throw WhikException(ErrorCode.COMMAND_NOT_FOUND)
        CommandCompletion.acknowledge(command, success, clock.instant(), findDevice(deviceId), rentalOf(command), reservedCouponOf(command))
    }

    /** 응답 시간이 지난 명령을 실패로 처리한다 (잠금 해제면 대여 취소). 한 건씩 트랜잭션을 나눠 한 건의 실패가 나머지를 막지 않게 한다 */
    fun expireOverdue(): Int {
        val ids = tx.read { commandRepository.findOverdueIds(clock.instant(), BATCH_SIZE) }
        ids.forEach { id -> runCatching { tx.write { expire(id) } }.onFailure { log.warn("명령 시간 초과 처리 실패 commandId={}", id, it) } }
        return ids.size
    }

    private fun expire(commandId: Long) {
        val command = commandRepository.findById(commandId) ?: return
        if (!command.status.isOpen()) return
        CommandCompletion.expire(command, clock.instant(), findDevice(command.deviceId), rentalOf(command), reservedCouponOf(command))
    }

    private fun findDevice(deviceId: Long): Device = deviceRepository.findById(deviceId) ?: throw WhikException(ErrorCode.DEVICE_NOT_FOUND)

    private fun rentalOf(command: DeviceCommand): Rental? = command.rentalId?.let(rentalRepository::findById)

    private fun reservedCouponOf(command: DeviceCommand): Coupon? =
        command.rentalId?.let { couponRepository.findByRentalIdAndStatus(it, CouponStatus.RESERVED) }

    companion object {
        const val BATCH_SIZE = 100
    }
}
