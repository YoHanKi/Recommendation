package com.whik.application.rental

import com.whik.domain.command.DeviceCommand
import com.whik.domain.command.DeviceCommandRepository
import com.whik.domain.common.GeoPoint
import com.whik.domain.device.DeviceRepository
import com.whik.domain.rental.RentalRepository
import com.whik.domain.zone.ReturnZonePolicy
import com.whik.domain.zone.ZoneRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/**
 * 반납: 반납 위치를 확인하고(운영 구역 안, 주차 금지 구역 밖), 요금을 확정하고(FareSettlement) RentalEnded 이벤트를 발행한다.
 * 반납할 수 없는 위치면 대여는 계속되고 요금도 계속 오른다. 반납은 요청 시각으로 확정하고 잠금 명령은 뒤따른다
 * (기기 통신 장애가 이용자 요금을 늘리지 않게. 잠금 응답이 없으면 기기를 점검 필요로 둔다). 일시정지 중에도 반납할 수 있다.
 * 결제는 결제 도메인이 이벤트를 받아 커밋 후에 따로 한다.
 */
@Service
class ReturnService(
    private val rentalRepository: RentalRepository,
    private val deviceRepository: DeviceRepository,
    private val zoneRepository: ZoneRepository,
    private val commandRepository: DeviceCommandRepository,
    private val fareSettlement: FareSettlement,
    private val eventPublisher: ApplicationEventPublisher,
    private val clock: Clock,
) {
    @Transactional
    fun returnDevice(
        memberId: Long,
        rentalId: Long,
        latitude: Double,
        longitude: Double,
    ): RentalResult.Detail {
        val rental = rentalRepository.findById(rentalId) ?: throw WhikException(ErrorCode.RENTAL_NOT_FOUND)
        rental.ensureOwnedBy(memberId)
        rental.ensureActive()
        val position = GeoPoint(latitude, longitude)
        ReturnZonePolicy.check(position, zoneRepository.findActiveCandidates(position))
        val device = deviceRepository.findById(rental.deviceId) ?: throw WhikException(ErrorCode.DEVICE_NOT_FOUND)
        val now = clock.instant()

        val ended = rental.end(memberId, now, position, fareSettlement.settle(rental, now))
        device.endRental(position, now)
        commandRepository.save(DeviceCommand.lock(device.id, rental.id, now))
        eventPublisher.publishEvent(ended)
        return RentalResult.Detail.of(rental, payment = null)
    }
}
