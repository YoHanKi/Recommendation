package com.whik.application.rental

import com.whik.domain.command.DeviceCommand
import com.whik.domain.command.DeviceCommandRepository
import com.whik.domain.rental.RentalPauseRepository
import com.whik.domain.rental.RentalRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/**
 * 일시정지·다시 타기. 정지하면 잠금 명령, 다시 타면 잠금 해제(RESUME) 명령을 남긴다.
 * 정지 시작 후 15분까지는 분당 요금의 50%, 그 뒤는 정상 요금이다 (요금 정책 값, 가정값). 계산은 반납 때 FareCalculator가 한다.
 */
@Service
class RentalPauseService(
    private val rentalRepository: RentalRepository,
    private val pauseRepository: RentalPauseRepository,
    private val commandRepository: DeviceCommandRepository,
    private val clock: Clock,
) {
    @Transactional
    fun pause(
        memberId: Long,
        rentalId: Long,
    ): RentalResult.Detail {
        val rental = rentalRepository.findById(rentalId) ?: throw WhikException(ErrorCode.RENTAL_NOT_FOUND)
        val now = clock.instant()
        pauseRepository.save(rental.pause(memberId, now))
        commandRepository.save(DeviceCommand.lock(rental.deviceId, rental.id, now))
        return RentalResult.Detail.of(rental, payment = null)
    }

    @Transactional
    fun resume(
        memberId: Long,
        rentalId: Long,
    ): RentalResult.Detail {
        val rental = rentalRepository.findById(rentalId) ?: throw WhikException(ErrorCode.RENTAL_NOT_FOUND)
        val now = clock.instant()
        rental.resume(memberId, pauseRepository.findOpenByRentalId(rentalId), now)
        commandRepository.save(DeviceCommand.resume(rental.deviceId, rental.id, now))
        return RentalResult.Detail.of(rental, payment = null)
    }
}
