package com.whik.application.rental

import com.whik.domain.device.DeviceRepository
import com.whik.domain.rental.Reservation
import com.whik.domain.rental.ReservationRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import com.whik.support.tx.TransactionRunner
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/**
 * 기기 예약: 10분 무료로 잡아 둔다. 빌릴 자격이 있어야 예약할 수 있다 (자격 없는 사람이 기기를 묶어 두지 못하게).
 * 같은 기기를 동시에 예약하면 둘 다 AVAILABLE을 읽을 수 있다 (대여 동시성 P2와 같다. Phase 3에서 확인).
 */
@Service
class ReservationService(
    private val eligibilityReader: RentalEligibilityReader,
    private val reservationRepository: ReservationRepository,
    private val deviceRepository: DeviceRepository,
    private val tx: TransactionRunner,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    fun reserve(
        memberId: Long,
        deviceId: Long,
    ): ReservationResult.Detail {
        val now = clock.instant()
        eligibilityReader.check(memberId, now)
        reservationRepository.findActiveByMemberId(memberId)?.let { previous ->
            previous.lapse(now)
            deviceRepository.findById(previous.deviceId)?.releaseReservation()
        }
        val device = deviceRepository.findById(deviceId) ?: throw WhikException(ErrorCode.DEVICE_NOT_FOUND)
        device.reserve()
        return ReservationResult.Detail.from(reservationRepository.save(Reservation.reserve(memberId, deviceId, now)))
    }

    @Transactional
    fun cancel(
        memberId: Long,
        reservationId: Long,
    ) {
        val reservation = reservationRepository.findById(reservationId) ?: throw WhikException(ErrorCode.RESERVATION_NOT_FOUND)
        reservation.cancel(memberId, clock.instant())
        deviceRepository.findById(reservation.deviceId)?.releaseReservation()
    }

    /** 시간이 지난 예약을 만료시키고 기기를 풀어 준다. 한 건씩 트랜잭션 */
    fun expireOverdue(): Int {
        val ids = tx.read { reservationRepository.findOverdueIds(clock.instant(), BATCH_SIZE) }
        ids.forEach { id -> runCatching { tx.write { expire(id) } }.onFailure { log.warn("예약 만료 실패 reservationId={}", id, it) } }
        return ids.size
    }

    private fun expire(reservationId: Long) {
        val reservation = reservationRepository.findById(reservationId) ?: return
        reservation.expire(clock.instant())
        deviceRepository.findById(reservation.deviceId)?.releaseReservation()
    }

    companion object {
        const val BATCH_SIZE = 100
    }
}
