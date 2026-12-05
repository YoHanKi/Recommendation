package com.whik.domain.command

import com.whik.domain.device.Device
import com.whik.domain.promotion.Coupon
import com.whik.domain.rental.Rental
import java.time.Instant

/**
 * 명령 결과를 대여·기기·쿠폰에 반영한다. 세 도메인을 함께 바꾸므로 정책 object로 둔다.
 *
 * | 명령 | 성공 | 실패·응답 없음 |
 * |---|---|---|
 * | UNLOCK | 대여 ACTIVE (과금 시작) | 대여 CANCELED, 기기 선점 해제, 묶인 쿠폰 반환 (요금 없음) |
 * | LOCK | - | 기기 점검 필요 (대여 목록에서 뺌) |
 * | SET_SPEED_LIMIT | - | - (다음 위치 보고 때 다시 판정하지 않는다: 기기에 내려 둔 값은 이미 바뀌었다) |
 *
 * @param rental UNLOCK·LOCK 명령의 대여
 * @param reservedCoupon UNLOCK 실패 때 돌려줄, 대여에 묶인 쿠폰
 */
object CommandCompletion {
    fun acknowledge(
        command: DeviceCommand,
        success: Boolean,
        at: Instant,
        device: Device,
        rental: Rental?,
        reservedCoupon: Coupon?,
    ) {
        if (!command.complete(success, at)) return
        if (success) onSuccess(command, at, rental) else onFailure(command, at, device, rental, reservedCoupon)
    }

    fun expire(
        command: DeviceCommand,
        at: Instant,
        device: Device,
        rental: Rental?,
        reservedCoupon: Coupon?,
    ) {
        command.expire(at)
        onFailure(command, at, device, rental, reservedCoupon)
    }

    private fun onSuccess(
        command: DeviceCommand,
        at: Instant,
        rental: Rental?,
    ) {
        if (command.type == CommandType.UNLOCK) checkNotNull(rental).activate(at)
    }

    private fun onFailure(
        command: DeviceCommand,
        at: Instant,
        device: Device,
        rental: Rental?,
        reservedCoupon: Coupon?,
    ) {
        when (command.type) {
            CommandType.UNLOCK -> {
                checkNotNull(rental).cancel(at)
                device.cancelRental()
                reservedCoupon?.release()
            }
            CommandType.LOCK -> device.markNeedsInspection()
            CommandType.SET_SPEED_LIMIT, CommandType.WARN, CommandType.RESUME -> Unit
        }
    }
}
