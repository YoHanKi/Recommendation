package com.whik.application.rental

import com.whik.domain.common.GeoPoint
import com.whik.domain.device.DeviceRepository
import com.whik.domain.pricing.FareCalculator
import com.whik.domain.pricing.FarePolicyRepository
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
 * 반납: 반납 위치를 확인하고(운영 구역 안, 주차 금지 구역 밖), 요금을 확정하고 RentalEnded 이벤트를 발행한다.
 * 반납할 수 없는 위치면 대여는 ACTIVE로 남고 요금은 계속 오른다. 결제는 결제 도메인이 이벤트를 받아 커밋 후에 따로 한다.
 * 반납 서비스가 결제까지 알면 PG 호출이 반납 트랜잭션에 들어오고 이 클래스가 뚱뚱해진다.
 */
@Service
class ReturnService(
    private val rentalRepository: RentalRepository,
    private val deviceRepository: DeviceRepository,
    private val farePolicyRepository: FarePolicyRepository,
    private val zoneRepository: ZoneRepository,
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
        val position = GeoPoint(latitude, longitude)
        ReturnZonePolicy.check(position, zoneRepository.findActiveCandidates(position))
        val device = deviceRepository.findById(rental.deviceId) ?: throw WhikException(ErrorCode.DEVICE_NOT_FOUND)
        val policy = farePolicyRepository.findById(rental.farePolicyId) ?: throw WhikException(ErrorCode.FARE_POLICY_NOT_FOUND)
        val now = clock.instant()

        val ended = rental.end(memberId, now, position, FareCalculator.calculate(policy, rental.startedAt, now))
        device.endRental(position)
        eventPublisher.publishEvent(ended)
        return RentalResult.Detail.of(rental, payment = null)
    }
}
