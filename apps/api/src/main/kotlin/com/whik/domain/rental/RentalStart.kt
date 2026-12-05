package com.whik.domain.rental

import com.whik.domain.device.Device
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import java.time.Instant

/**
 * 대여를 시작할 때 기기를 잡는 규칙 (기기·예약 두 도메인 개념).
 * - 이 기기를 예약했으면: 예약을 쓰고 예약된 기기를 빌린다
 * - 다른 기기를 예약 중이면: 거절 (예약을 취소하고 빌린다)
 * - 시간이 지났지만 아직 만료 처리되지 않은 이 기기의 내 예약: 여기서 만료시키고 기기를 풀어 준다.
 *   다른 기기의 예약이면 그 기기를 풀어 줄 수 없으므로 만료 배치에 맡긴다 (여기서 만료 상태로 바꾸면 배치가 찾지 못해 그 기기가 계속 RESERVED로 남는다)
 */
object RentalStart {
    fun claimDevice(
        device: Device,
        reservation: Reservation?,
        at: Instant,
    ) {
        if (reservation != null && !reservation.isHoldingAt(at) && reservation.deviceId == device.id) {
            reservation.expire(at)
            device.releaseReservation()
        }
        val holding = reservation?.takeIf { it.isHoldingAt(at) }
        when {
            holding == null -> device.startRental()
            holding.deviceId == device.id -> {
                holding.use(at)
                device.startReservedRental()
            }
            else -> throw WhikException(ErrorCode.RESERVATION_EXISTS)
        }
    }
}
